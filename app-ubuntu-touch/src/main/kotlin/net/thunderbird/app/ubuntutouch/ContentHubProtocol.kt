package net.thunderbird.app.ubuntutouch

import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.Struct
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.DBusMemberName
import org.freedesktop.dbus.annotations.Position
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.Variant

internal const val CONTENT_HUB_SERVICE = "com.lomiri.content.dbus.Service"

@JvmSuppressWildcards
@DBusInterfaceName("com.lomiri.content.dbus.Service")
internal interface ContentHubServiceWire : DBusInterface {
    @DBusMemberName("KnownDestinationsForType")
    fun knownDestinationsForType(type: String): List<Variant<*>>

    @DBusMemberName("CreateExportToPeer")
    fun createExportToPeer(peer: String, app: String, type: String): DBusPath
}

@JvmSuppressWildcards
@DBusInterfaceName("com.lomiri.content.dbus.Transfer")
internal interface ContentHubTransferWire : DBusInterface {
    @DBusMemberName("Start")
    fun start()

    @DBusMemberName("State")
    fun state(): Int

    @DBusMemberName("Charge")
    fun charge(items: List<Variant<*>>)

    @DBusMemberName("Abort")
    fun abort()

    class StateChanged(path: String, val state: Int) : DBusSignal(path, state)
}

/** Platform item wire signature (sayss): stream type, stream bytes, display name, URI. */
internal class ContentHubFileItem(
    @field:Position(0) val streamType: String,
    @field:Position(1) val stream: ByteArray,
    @field:Position(2) val name: String,
    @field:Position(ITEM_URI_POSITION) val uri: String,
) : Struct()

internal fun contentHubExportPrefix(appId: String, label: String): String =
    contentHubTransferPrefix(appId, label, "export")

/** Transfer object-path prefix for [kind] (export, import or share); the hub escapes every non-alphanumeric byte. */
internal fun contentHubTransferPrefix(appId: String, label: String, kind: String): String {
    require(Regex("mail-demo\\.thomasredstone_mail-demo_[A-Za-z0-9.+~:-]{1,64}").matches(appId))
    // "unconfined" and "<profile> (unconfined)" both mean no confinement (e.g. a desktop session);
    // a confined label must be ours.
    val unconfined = label == "unconfined" || label.endsWith(" (unconfined)")
    check(unconfined || label == "$appId (enforce)") { "Application identity mismatch" }
    val component = appId.map { char ->
        if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9') {
            char.toString()
        } else {
            "_" + char.code.toString(HEX_RADIX).padStart(HEX_BYTE_WIDTH, '0')
        }
    }.joinToString("")
    return "/transfers/$component/$kind/"
}

internal fun contentHubState(value: Int): ExportBrokerState? = ExportBrokerState.entries.getOrNull(value)

/** Unknown wire shapes fail closed; unusable peer names/IDs are omitted, never silently rewritten into another peer. */
internal fun contentHubDestination(variant: Variant<*>): ExportDestination? {
    require(variant.sig == "(ssaysb)")
    val fields = when (val value = variant.value) {
        is Array<*> -> value
        is Struct -> value.parameters
        else -> error("Invalid Content Hub peer")
    }
    require(fields.size == PEER_FIELDS)
    val id = fields[0] as? String ?: error("Invalid Content Hub peer")
    val name = fields[1] as? String ?: error("Invalid Content Hub peer")
    val icon = fields[2]
    val validIcon = icon is ByteArray || (icon is List<*> && icon.all { it is Byte })
    require(validIcon && fields[PEER_ICON_NAME] is String && fields[PEER_DEFAULT] is Boolean)
    val validId = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,255}").matches(id)
    val unsafeName = name.any {
        Character.isISOControl(it) || Character.getType(it) == Character.FORMAT.toInt()
    }
    val validName = name.isNotBlank() && name.length <= MAX_PEER_NAME && !unsafeName
    return if (validId && validName) ExportDestination(id, name) else null
}

private const val HEX_RADIX = 16
private const val PEER_FIELDS = 5
private const val MAX_PEER_NAME = 512

private const val HEX_BYTE_WIDTH = 2
private const val PEER_ICON_NAME = 3
private const val PEER_DEFAULT = 4

private const val ITEM_URI_POSITION = 3

internal const val CONTENT_TYPE_ALL = "all"

private val CONTENT_HUB_TYPES = setOf(
    CONTENT_TYPE_ALL, "documents", "pictures", "music", "contacts", "videos", "links", "ebooks", "text", "events",
    "unknown",
)

internal fun isContentHubType(type: String): Boolean = type in CONTENT_HUB_TYPES

/** Content Hub's coarse type id for a MIME type, so the peer picker only offers apps that can handle the file. */
internal fun contentHubTypeFor(mimeType: String): String {
    val mime = mimeType.substringBefore(';').trim().lowercase(java.util.Locale.ROOT)
    return when {
        mime.startsWith("image/") -> "pictures"

        mime.startsWith("audio/") -> "music"

        mime.startsWith("video/") -> "videos"

        mime == "text/vcard" || mime == "text/x-vcard" -> "contacts"

        mime == "text/calendar" -> "events"

        mime == "application/epub+zip" -> "ebooks"

        mime == "text/plain" -> "text"

        mime == "application/pdf" || mime.startsWith("text/") || mime in DOCUMENT_MIME_TYPES ||
            DOCUMENT_MIME_PREFIXES.any { mime.startsWith(it) } -> "documents"

        else -> CONTENT_TYPE_ALL
    }
}

private val DOCUMENT_MIME_TYPES = setOf("application/rtf", "application/msword", "application/json", "application/xml")
private val DOCUMENT_MIME_PREFIXES = listOf(
    "application/vnd.oasis.opendocument.",
    "application/vnd.openxmlformats-officedocument.",
    "application/vnd.ms-",
)

/** The hub's service name for [appId]'s handler: one escaped element, as the transfer paths use. */
internal fun contentHubHandlerName(appId: String): String =
    "com.lomiri.content.handler." + contentHubTransferPrefix(appId, "unconfined", "x").split('/')[2]

/** Import side of the Service interface. Kept apart from the export wire so each fixture implements one side. */
@JvmSuppressWildcards
@DBusInterfaceName("com.lomiri.content.dbus.Service")
internal interface ContentHubImportServiceWire : DBusInterface {
    @DBusMemberName("KnownSourcesForType")
    fun knownSourcesForType(type: String): List<Variant<*>>

    @DBusMemberName("CreateImportFromPeer")
    fun createImportFromPeer(peer: String, app: String, type: String): DBusPath

    @DBusMemberName("RegisterImportExportHandler")
    fun registerImportExportHandler(id: String, handler: String)
}

@JvmSuppressWildcards
@DBusInterfaceName("com.lomiri.content.dbus.Transfer")
internal interface ContentHubImportTransferWire : DBusInterface {
    @DBusMemberName("Start")
    fun start()

    @DBusMemberName("State")
    fun state(): Int

    @DBusMemberName("Collect")
    fun collect(): List<Variant<*>>

    @DBusMemberName("Finalize")
    fun finish()

    @DBusMemberName("Abort")
    fun abort()
}

/** Called by the hub on the app's own service name when another app shares or hands over files. */
@DBusInterfaceName("com.lomiri.content.dbus.Handler")
internal interface ContentHubHandlerWire : DBusInterface {
    @DBusMemberName("HandleImport")
    fun handleImport(transfer: DBusPath)

    @DBusMemberName("HandleExport")
    fun handleExport(transfer: DBusPath)

    @DBusMemberName("HandleShare")
    fun handleShare(transfer: DBusPath)
}

/** The URI of one collected (sayss) item. Unknown shapes fail closed. */
internal fun contentHubItemUri(variant: Variant<*>): String {
    require(variant.sig == "(sayss)")
    val fields = when (val value = variant.value) {
        is Array<*> -> value
        is Struct -> value.parameters
        else -> error("Invalid Content Hub item")
    }
    require(fields.size == ITEM_FIELDS)
    return fields[ITEM_URI_POSITION] as? String ?: error("Invalid Content Hub item")
}

private const val ITEM_FIELDS = 4
