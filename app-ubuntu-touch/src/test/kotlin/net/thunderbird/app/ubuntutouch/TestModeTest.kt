package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import com.fsck.k9.mail.ssl.createPlainSocket
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import net.thunderbird.feature.account.AccountIdFactory
import okhttp3.Request
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TestModeTest {
    @get:Rule val directory = TemporaryFolder()

    private val mode = TestMode(setOf("100.105.229.93", "localhost", "Test.Example"))

    private fun environment(data: Path, vararg more: Pair<String, String>) =
        mapOf("XDG_DATA_HOME" to data.toString(), TEST_MODE_VARIABLE to "1") + more

    @Test
    fun `the check interval override applies in test mode only and never turns checking on`() {
        val short = mapOf(TEST_CHECK_INTERVAL_VARIABLE to "5")
        val account = { minutes: Int ->
            folderDefaultsAccount(AccountIdFactory.create()).copy(automaticCheckIntervalMinutes = minutes)
        }
        assertThat(checkPeriod(mode, short)(account(15))).isEqualTo(5.seconds)
        assertThat(checkPeriod(mode, short)(account(0))).isEqualTo(Duration.ZERO)
        assertThat(checkPeriod(null, short)(account(15))).isEqualTo(15.minutes)
        assertThat(checkPeriod(mode, emptyMap())(account(15))).isEqualTo(15.minutes)
    }

    @Test
    fun `non allowed host is refused for IMAP direct TLS and the STARTTLS upgrade`() {
        val factory = JvmTrustedSocketFactory(hosts = mode)
        failsWith<HostNotAllowedException> { factory.createSocket(null, "imap.real-provider.example", 993, null) }
        ServerSocket(0).use { server ->
            val plain = java.net.Socket("localhost", server.localPort)
            plain.use {
                failsWith<HostNotAllowedException> {
                    factory.createSocket(plain, "imap.real-provider.example", 143, null)
                }
            }
        }
    }

    @Test
    fun `non allowed host is refused for the plain connection that IMAP and SMTP open before STARTTLS`() {
        val factory = JvmTrustedSocketFactory(hosts = mode)
        factory.createPlainSocket().use { socket ->
            val error = failsWith<HostNotAllowedException> {
                socket.connect(InetSocketAddress.createUnresolved("smtp.real-provider.example", 587), 1000)
            }
            assertThat(error.message!!).contains("smtp.real-provider.example")
        }
    }

    @Test
    fun `an allowed host connects through the guarded plain socket`() {
        val factory = JvmTrustedSocketFactory(hosts = mode)
        ServerSocket(0).use { server ->
            factory.createPlainSocket().use { socket ->
                socket.connect(InetSocketAddress("localhost", server.localPort), 2000)
                assertThat(socket.isConnected).isTrue()
            }
        }
    }

    @Test
    fun `a literal address of an allowed name is accepted only when the literal is allowed`() {
        val factory = JvmTrustedSocketFactory(hosts = TestMode(setOf("localhost")))
        ServerSocket(0).use { server ->
            factory.createPlainSocket().use { socket ->
                // Resolved from the allowed name: fine. A different literal is not.
                socket.connect(InetSocketAddress("localhost", server.localPort), 2000)
            }
            factory.createPlainSocket().use { socket ->
                failsWith<HostNotAllowedException> {
                    socket.connect(InetSocketAddress("192.0.2.1", server.localPort), 200)
                }
            }
        }
    }

    @Test
    fun `plain factory outside test mode is unrestricted`() {
        val factory = JvmTrustedSocketFactory(hosts = UnrestrictedHosts)
        factory.createPlainSocket().use { assertThat(it is GuardedSocket).isFalse() }
    }

    @Test
    fun `non allowed host is refused for OAuth token and profile requests`() = runBlocking {
        JdkOAuthTokenHttp(hosts = mode).use { http ->
            failsWith<HostNotAllowedException> {
                http.post(URI("https://oauth2.googleapis.com/token"), mapOf("a" to "b"))
            }
            failsWith<HostNotAllowedException> {
                http.get(URI("https://openidconnect.googleapis.com/v1/userinfo"), "fake-token")
            }
        }
        Unit
    }

    @Test
    fun `non allowed host is refused for the HTTP client used by server discovery`() {
        val client = guardedOkHttpClient(mode)
        val error = runCatching {
            client.newCall(
                Request.Builder().url("https://autoconfig.real-provider.example/mail/config-v1.1.xml").build(),
            )
                .execute()
        }.exceptionOrNull()
        assertThat(generateSequence(error) { it.cause }.any { it is HostNotAllowedException }).isTrue()
    }

    @Test
    fun `real credential stores are never constructed in test mode`() {
        var constructed = false
        val store = credentialStoreFor(mode, directory.root.toPath()) {
            constructed = true
            error("the real credential store must not be built in test mode")
        }
        store.write("key", "value".toByteArray())
        assertThat(String(store.read("key")!!)).isEqualTo("value")
        assertThat(constructed).isFalse()
        assertThat(Files.isDirectory(directory.root.toPath().resolve("test-credentials"))).isTrue()
    }

    @Test
    fun `real credential store is used when test mode is off`() {
        val real = FileCredentialStore(directory.root.toPath().resolve("real"))
        assertThat(credentialStoreFor(null, directory.root.toPath()) { real } === real).isTrue()
    }

    @Test
    fun `file credential store round trips overwrites and deletes`() {
        val store = FileCredentialStore(directory.root.toPath().resolve("c"))
        assertThat(store.read("a")).isNull()
        store.write("a", byteArrayOf(1, 2))
        store.write("a", byteArrayOf(3))
        assertThat(store.read("a")!!.toList()).isEqualTo(listOf<Byte>(3))
        store.delete("a")
        assertThat(store.read("a")).isNull()
    }

    @Test
    fun `start up refuses the real data directory`() {
        val home = directory.newFolder("home").toPath()
        val real = home.resolve(".local/share/mail-demo.thomasredstone")
        // By default (no XDG_DATA_HOME), by explicit XDG_DATA_HOME, and via the dir's parent or a dot-dot path.
        failsWith<TestModeException> { testModeFromEnvironment(mapOf(TEST_MODE_VARIABLE to "1"), home) }
        failsWith<TestModeException> {
            testModeFromEnvironment(environment(home.resolve(".local/share")), home)
        }
        failsWith<TestModeException> {
            testModeFromEnvironment(environment(home.resolve(".local/share/x/..")), home)
        }
        failsWith<TestModeException> {
            testModeFromEnvironment(environment(home.resolve(".local/share/../share")), home)
        }
        Files.createDirectories(real)
        val link = home.resolve("innocent")
        Files.createSymbolicLink(link, home.resolve(".local/share"))
        failsWith<TestModeException> { testModeFromEnvironment(environment(link), home) }
    }

    @Test
    fun `start up refuses a real data directory given through HOME when user home differs`() {
        val home = directory.newFolder("home").toPath()
        val other = directory.newFolder("other").toPath()
        failsWith<TestModeException> {
            testModeFromEnvironment(
                mapOf(
                    TEST_MODE_VARIABLE to "1",
                    "HOME" to home.toString(),
                    "XDG_DATA_HOME" to home.resolve(".local/share").toString(),
                ),
                other,
            )
        }
    }

    @Test
    fun `start up with a scratch directory is accepted and logs one line with the allowed hosts`() {
        val lines = mutableListOf<String>()
        val home = directory.newFolder("home").toPath()
        val scratch = directory.newFolder("scratch").toPath()
        try {
            val started = startTestMode(
                environment(scratch, TEST_ALLOWED_HOSTS_VARIABLE to " 100.105.229.93 , Mail.Test "),
                home,
                lines::add,
            )
            assertThat(started!!.allowedHosts).isEqualTo(setOf("100.105.229.93", "mail.test"))
            assertThat(lines.size).isEqualTo(1)
            assertThat(lines.single()).contains("Test mode ON")
            assertThat(lines.single()).contains("100.105.229.93")
            failsWith<HostNotAllowedException> { ActiveHostPolicy.current.require("evil.example") }
        } finally {
            ActiveHostPolicy.install(UnrestrictedHosts)
        }
    }

    @Test
    fun `switch parsing fails closed`() {
        val home = directory.newFolder("home").toPath()
        val scratch = directory.newFolder("scratch").toPath()
        assertThat(testModeFromEnvironment(mapOf("XDG_DATA_HOME" to scratch.toString()), home)).isNull()
        assertThat(testModeFromEnvironment(mapOf(TEST_MODE_VARIABLE to "0"), home)).isNull()
        failsWith<TestModeException> {
            testModeFromEnvironment(environment(scratch, TEST_MODE_VARIABLE to "true"), home)
        }
        failsWith<TestModeException> {
            testModeFromEnvironment(environment(scratch, TEST_ALLOWED_HOSTS_VARIABLE to "host:993"), home)
        }
        failsWith<TestModeException> {
            testModeFromEnvironment(environment(scratch, TEST_ALLOWED_HOSTS_VARIABLE to "*.example"), home)
        }
        // No list means nothing is allowed.
        val none = testModeFromEnvironment(environment(scratch), home)!!
        failsWith<HostNotAllowedException> { none.require("localhost") }
    }
}

/** The thrown exception, checked with assertk (ADR-0003) and returned so a test can inspect it. */
private inline fun <reified T : Throwable> failsWith(block: () -> Any?): T {
    val error = runCatching { block() }.exceptionOrNull()
    assertThat(error).isNotNull().isInstanceOf<T>()
    return error as T
}
