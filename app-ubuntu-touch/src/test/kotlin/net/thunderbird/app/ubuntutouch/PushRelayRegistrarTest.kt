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

    private fun registrar(http: PushRelayHttp, credentials: CredentialStore, token: String? = "tok:1") =
        PushRelayRegistrar(directory, credentials, { token }, http)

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
        assertThat(body).isEqualTo("""{"token":"tok:1"}""")
        assertThat(Files.readString(directory.resolve("push-relay.json"))).doesNotContain("test-secret")
        assertThat(credentials.read("push-relay.fp4")).isNotNull()
        assertThat(Files.readString(directory.resolve("push-hints.json"))).contains("Home mail")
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
