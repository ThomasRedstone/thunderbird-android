package net.thunderbird.app.ubuntutouch

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.time.Duration
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.thunderbird.app.ubuntutouch.settings.UtAccountNotificationSettings
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.DBusMemberName
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusInterface

/**
 * Optional push relay (ut-mail-push). Off unless push-relay.json exists in the app data directory:
 * `{"relay_url":"http://100.x.y.z:30487","device_id":"fp4","device_secret":"...","accounts":{"home":"Home mail"}}`.
 * `accounts` names the relay's account ids; an optional `app_accounts` maps a relay id to the app's account id when
 * they differ (otherwise the same string is used).
 * The secret moves into the CredentialStore on first read and is removed from the file. The mailbox
 * passwords never reach the phone's side of this: only the relay holds them.
 *
 * Every push is sealed with a key derived from the device secret (see [pushKeyHex]). The push helper cannot read the
 * credential store, so a copy of the derived key (not the secret, which could register tokens) is kept in
 * `push-key` beside `push-hints.json`.
 */

internal data class PushRelayConfig(
    val relayUrl: String,
    val deviceId: String,
    val deviceSecret: String?,
    val accounts: Map<String, String>,
    val appAccounts: Map<String, String> = emptyMap(),
)

@Suppress("ReturnCount") // Each early return rejects one invalid field.
internal fun parsePushRelayConfig(text: String): PushRelayConfig? {
    val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
    val url = root.string("relay_url")?.trim()?.trimEnd('/') ?: return null
    val device = root.string("device_id") ?: return null
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    if (uri.scheme !in setOf("http", "https") || uri.host.isNullOrBlank()) return null
    if (!device.matches(Regex("[A-Za-z0-9_-]{1,64}"))) return null
    val accounts = root.stringMap("accounts")
    return PushRelayConfig(url, device, root.string("device_secret"), accounts, root.stringMap("app_accounts"))
}

private fun JsonObject.stringMap(key: String): Map<String, String> =
    (this[key] as? JsonObject)?.mapNotNull { (k, value) ->
        (value as? JsonPrimitive)?.contentOrNull?.let { k to it }
    }.orEmpty().toMap()

private fun JsonObject.string(key: String) = this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

/** Label mixed into the device secret to give push its own key; the relay uses the same one. */
internal const val PUSH_KEY_LABEL = "ut-mail-push v1"

/** The key the relay seals pushes with: HMAC-SHA256(deviceSecret, label), as 64 hex characters. */
internal fun pushKeyHex(deviceSecret: String): String {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(deviceSecret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
    return mac.doFinal(PUSH_KEY_LABEL.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}

/** The path element rule of lomiri-push-service: every byte outside [A-Za-z0-9] becomes _xx. */
internal fun quotePushPathElement(element: String): String = buildString {
    for (byte in element.toByteArray(Charsets.UTF_8)) {
        val c = byte.toInt() and BYTE_MASK
        if (c.toChar() in 'a'..'z' || c.toChar() in 'A'..'Z' || c.toChar() in '0'..'9') {
            append(c.toChar())
        } else {
            append('_').append("%02x".format(c))
        }
    }
}

internal fun interface PushTokenSource {
    /** Null when the push service is unavailable (desktop, or the service is not running). */
    fun token(): String?
}

@JvmSuppressWildcards
@DBusInterfaceName("com.lomiri.PushNotifications")
internal interface PushNotificationsWire : DBusInterface {
    @DBusMemberName("Register")
    fun register(appId: String): String
}

/** Asks lomiri-push-service for this app's token. Blocking; IO callers only. */
internal class DbusPushTokenSource(private val appId: String) : PushTokenSource {
    override fun token(): String? = runCatching {
        val packageName = appId.substringBefore('_')
        DBusConnectionBuilder.forSessionBus().build().use { connection ->
            connection.getRemoteObject(
                "com.lomiri.PushNotifications",
                "/com/lomiri/PushNotifications/" + quotePushPathElement(packageName),
                PushNotificationsWire::class.java,
            ).register(appId).takeIf { it.isNotBlank() }
        }
    }.getOrNull()
}

internal fun interface PushRelayHttp {
    /** Returns the HTTP status; throws on a transport failure. */
    fun put(url: String, bearer: String, body: String): Int
}

internal class JdkPushRelayHttp : PushRelayHttp {
    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(CONNECT_SECONDS)).build()

    override fun put(url: String, bearer: String, body: String): Int = client.send(
        HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(REQUEST_SECONDS))
            .header("Authorization", "Bearer $bearer").header("Content-Type", "application/json")
            .PUT(HttpRequest.BodyPublishers.ofString(body)).build(),
        HttpResponse.BodyHandlers.discarding(),
    ).statusCode()
}

internal enum class PushRelayResult { DISABLED, UNCHANGED, REGISTERED, NO_TOKEN, REJECTED, FAILED }

internal class PushRelayRegistrar(
    private val directory: Path,
    private val credentials: CredentialStore,
    private val tokens: PushTokenSource,
    private val http: PushRelayHttp,
    /** The app's per account choice to show sender and subject, by the app's account id. Default off. */
    private val contentChoices: () -> Map<String, Boolean> = { emptyMap() },
) {
    private val configPath = directory.resolve("push-relay.json")
    private val registeredPath = directory.resolve("push-relay.registered")
    private val hintsPath = directory.resolve("push-hints.json")
    private val keyPath = directory.resolve("push-key")

    /** Run on launch, off the UI thread. Never throws: push is an extra, not a requirement. */
    @Suppress("ReturnCount") // One early return per stage that can end the attempt.
    fun registerIfNeeded(): PushRelayResult {
        val config = try {
            parsePushRelayConfig(Files.readString(configPath))
        } catch (_: NoSuchFileException) {
            null
        } ?: return PushRelayResult.DISABLED
        val secret = secretFor(config) ?: return PushRelayResult.DISABLED
        writeHints(config.accounts, config.appAccounts)
        atomicWrite(keyPath, pushKeyHex(secret))
        val token = tokens.token() ?: return PushRelayResult.NO_TOKEN
        val content = contentFor(config)
        val fingerprint = fingerprint(config, token, content)
        if (readRegistered() == fingerprint) return PushRelayResult.UNCHANGED
        val status = try {
            http.put(
                "${config.relayUrl}/v1/devices/${config.deviceId}/token",
                secret,
                buildJsonObject {
                    put("token", JsonPrimitive(token))
                    put("content", buildJsonObject { content.forEach { (id, on) -> put(id, JsonPrimitive(on)) } })
                }.toString(),
            )
        } catch (_: Exception) {
            return PushRelayResult.FAILED
        }
        return when (status) {
            in HTTP_OK..HTTP_LAST_SUCCESS -> {
                atomicWrite(registeredPath, fingerprint)
                PushRelayResult.REGISTERED
            }

            HTTP_UNAUTHORIZED, HTTP_FORBIDDEN, HTTP_NOT_FOUND -> PushRelayResult.REJECTED

            else -> PushRelayResult.FAILED
        }
    }

    private fun secretFor(config: PushRelayConfig): String? {
        val key = "push-relay.${config.deviceId}"
        val inFile = config.deviceSecret
        if (inFile != null) {
            credentials.write(key, inFile.toByteArray(Charsets.UTF_8))
            val sanitised = buildJsonObject {
                put("relay_url", JsonPrimitive(config.relayUrl))
                put("device_id", JsonPrimitive(config.deviceId))
                put(
                    "accounts",
                    buildJsonObject { config.accounts.forEach { (id, name) -> put(id, JsonPrimitive(name)) } },
                )
                if (config.appAccounts.isNotEmpty()) {
                    put(
                        "app_accounts",
                        buildJsonObject { config.appAccounts.forEach { (id, app) -> put(id, JsonPrimitive(app)) } },
                    )
                }
            }
            atomicWrite(configPath, sanitised.toString())
        }
        return credentials.read(key)?.toString(Charsets.UTF_8)?.takeIf { it.isNotBlank() }
    }

    /** The relay account id to whether the app wants sender and subject for it. Off unless the user turned it on. */
    private fun contentFor(config: PushRelayConfig): Map<String, Boolean> {
        val chosen = contentChoices()
        return config.accounts.keys.sorted().associateWith { chosen[config.appAccounts[it] ?: it] == true }
    }

    private fun writeHints(accounts: Map<String, String>, appAccounts: Map<String, String>) {
        atomicWrite(
            hintsPath,
            buildJsonObject {
                put("accounts", buildJsonObject { accounts.forEach { (id, name) -> put(id, JsonPrimitive(name)) } })
                // So a tapped card can open the right account: relay id to app account id (default: the same id).
                put(
                    "app_accounts",
                    buildJsonObject {
                        appAccounts.forEach { (id, app) -> put(id, JsonPrimitive(app)) }
                    },
                )
            }.toString(),
        )
    }

    private fun readRegistered() = try {
        Files.readString(registeredPath)
    } catch (_: NoSuchFileException) {
        null
    }

    private fun fingerprint(config: PushRelayConfig, token: String, content: Map<String, Boolean>) =
        MessageDigest.getInstance("SHA-256")
            .digest("${config.relayUrl}\n${config.deviceId}\n$token\n$content".toByteArray())
            .joinToString("") { "%02x".format(it) }

    private fun atomicWrite(destination: Path, text: String) {
        val temporary = Files.createTempFile(
            directory,
            ".push-",
            ".tmp",
            java.nio.file.attribute.PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")),
        )
        try {
            Files.writeString(temporary, text)
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }
}

/** Off unless push-relay.json exists. A daemon thread, so a slow relay can neither delay start nor hold exit. */
internal fun registerPushRelayInBackground(
    credentials: CredentialStore,
    notificationSettings: UtAccountNotificationSettings,
) {
    val appId = System.getenv("APP_ID") ?: return
    Thread({
        PushRelayRegistrar(
            mailDatabasePath().parent,
            credentials,
            DbusPushTokenSource(appId),
            JdkPushRelayHttp(),
            { notificationSettings.pushContentChoices() },
        ).registerIfNeeded()
    }, "push-relay-registration").apply { isDaemon = true }.start()
}

private const val CONNECT_SECONDS = 10L
private const val REQUEST_SECONDS = 15L
private const val HTTP_OK = 200
private const val HTTP_LAST_SUCCESS = 299
private const val HTTP_UNAUTHORIZED = 401
private const val HTTP_FORBIDDEN = 403
private const val HTTP_NOT_FOUND = 404
private const val BYTE_MASK = 0xff
