package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import java.nio.file.Files
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PushRelayRegistrarTest {
    @get:Rule val folder = TemporaryFolder()

    private class MemoryCredentials : CredentialStore {
        val values = mutableMapOf<String, ByteArray>()
        override fun read(key: String) = values[key]
        override fun write(key: String, value: ByteArray) {
            values[key] = value
        }
        override fun delete(key: String) {
            values.remove(key)
        }
    }

    private class Recorder(var status: Int = 204, var fail: Boolean = false) : PushRelayHttp {
        val calls = mutableListOf<Triple<String, String, String>>()
        override fun put(url: String, bearer: String, body: String): Int {
            calls += Triple(url, bearer, body)
            if (fail) error("offline")
            return status
        }
    }

    private val directory get() = folder.root.toPath()
    private val config = """{"relay_url":"http://100.64.0.9:30487/","device_id":"fp4",""" +
        """"device_secret":"test-secret-0123456789","accounts":{"home":"Home mail"}}"""

    private fun registrar(
        http: PushRelayHttp,
        credentials: CredentialStore,
        token: String? = "tok:1",
        content: Map<String, Boolean> = emptyMap(),
    ) = PushRelayRegistrar(directory, credentials, { token }, http, { content })

    @Test
    fun `without a config file nothing happens and no request is made`() {
        val http = Recorder()
        assertThat(registrar(http, MemoryCredentials()).registerIfNeeded()).isEqualTo(PushRelayResult.DISABLED)
        assertThat(http.calls).isEmpty()
    }

    @Test
    fun `registers the token with the bearer secret and moves the secret into the credential store`() {
        Files.writeString(directory.resolve("push-relay.json"), config)
        val http = Recorder()
        val credentials = MemoryCredentials()
        assertThat(registrar(http, credentials).registerIfNeeded()).isEqualTo(PushRelayResult.REGISTERED)
        val (url, bearer, body) = http.calls.single()
        assertThat(url).isEqualTo("http://100.64.0.9:30487/v1/devices/fp4/token")
        assertThat(bearer).isEqualTo("test-secret-0123456789")
        assertThat(body).isEqualTo("""{"token":"tok:1","content":{"home":false}}""")
        assertThat(Files.readString(directory.resolve("push-relay.json"))).doesNotContain("test-secret")
        assertThat(credentials.read("push-relay.fp4")).isNotNull()
        assertThat(Files.readString(directory.resolve("push-hints.json"))).contains("Home mail")
    }

    @Test
    fun `sends the app's per account choice, and a changed choice registers again`() {
        Files.writeString(directory.resolve("push-relay.json"), config)
        val credentials = MemoryCredentials()
        val http = Recorder()
        registrar(http, credentials, content = mapOf("home" to true)).registerIfNeeded()
        assertThat(http.calls.single().third).isEqualTo("""{"token":"tok:1","content":{"home":true}}""")
        assertThat(
            registrar(http, credentials, content = mapOf("home" to true)).registerIfNeeded(),
        ).isEqualTo(PushRelayResult.UNCHANGED)
        assertThat(
            registrar(http, credentials, content = mapOf("home" to false)).registerIfNeeded(),
        ).isEqualTo(PushRelayResult.REGISTERED)
        assertThat(http.calls.last().third).isEqualTo("""{"token":"tok:1","content":{"home":false}}""")
    }

    @Test
    fun `app_accounts maps a relay account to the app's account id and survives the secret rewrite`() {
        Files.writeString(
            directory.resolve("push-relay.json"),
            """{"relay_url":"http://r:1","device_id":"fp4","device_secret":"test-secret-0123456789",""" +
                """"accounts":{"home":"Home","work":"Work"},"app_accounts":{"home":"uuid-1"}}""",
        )
        val http = Recorder()
        registrar(http, MemoryCredentials(), content = mapOf("uuid-1" to true, "work" to true)).registerIfNeeded()
        assertThat(http.calls.single().third).isEqualTo("""{"token":"tok:1","content":{"home":true,"work":true}}""")
        assertThat(Files.readString(directory.resolve("push-relay.json"))).contains("uuid-1")
    }

    @Test
    fun `keeps a helper readable copy of the derived key only, never the device secret`() {
        Files.writeString(directory.resolve("push-relay.json"), config)
        registrar(Recorder(), MemoryCredentials()).registerIfNeeded()
        val key = Files.readString(directory.resolve("push-key"))
        assertThat(key).isEqualTo(pushKeyHex("test-secret-0123456789"))
        assertThat(key).doesNotContain("test-secret")
    }

    @Test
    fun `derived key matches the vector shared with the relay and the helper`() {
        assertThat(pushKeyHex("vector-device-secret-0123456789")).isEqualTo(
            "2d77393ab99174556f3076a872f2aa02ae656e84a8c1efd411299f9e436ee9a1",
        )
    }

    @Test
    fun `an unchanged token is not sent again but a new one is`() {
        Files.writeString(directory.resolve("push-relay.json"), config)
        val credentials = MemoryCredentials()
        val http = Recorder()
        registrar(http, credentials).registerIfNeeded()
        assertThat(registrar(http, credentials).registerIfNeeded()).isEqualTo(PushRelayResult.UNCHANGED)
        assertThat(
            registrar(http, credentials, token = "tok:2").registerIfNeeded(),
        ).isEqualTo(PushRelayResult.REGISTERED)
        assertThat(http.calls.size).isEqualTo(2)
    }

    @Test
    fun `a failed request is retried on the next launch`() {
        Files.writeString(directory.resolve("push-relay.json"), config)
        val credentials = MemoryCredentials()
        assertThat(registrar(Recorder(fail = true), credentials).registerIfNeeded()).isEqualTo(PushRelayResult.FAILED)
        assertThat(
            registrar(Recorder(status = 401), credentials).registerIfNeeded(),
        ).isEqualTo(PushRelayResult.REJECTED)
        assertThat(registrar(Recorder(), credentials).registerIfNeeded()).isEqualTo(PushRelayResult.REGISTERED)
    }

    @Test
    fun `no push service means no request`() {
        Files.writeString(directory.resolve("push-relay.json"), config)
        val http = Recorder()
        assertThat(
            registrar(http, MemoryCredentials(), token = null).registerIfNeeded(),
        ).isEqualTo(PushRelayResult.NO_TOKEN)
        assertThat(http.calls).isEmpty()
    }

    @Test
    fun `config with a bad scheme or device id is ignored`() {
        assertThat(parsePushRelayConfig("""{"relay_url":"ftp://x","device_id":"fp4"}""")).isNull()
        assertThat(parsePushRelayConfig("""{"relay_url":"http://x:1","device_id":"a/b"}""")).isNull()
        assertThat(parsePushRelayConfig("not json")).isNull()
    }

    @Test
    fun `dbus path quoting follows lomiri-push-service`() {
        assertThat(quotePushPathElement("mail-demo.thomasredstone")).isEqualTo("mail_2ddemo_2ethomasredstone")
    }
}
