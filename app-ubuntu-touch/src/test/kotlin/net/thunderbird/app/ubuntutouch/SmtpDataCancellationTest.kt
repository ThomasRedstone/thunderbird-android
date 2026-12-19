package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.internet.BinaryTempFileBody
import java.net.InetAddress
import java.net.Socket
import java.nio.file.Files
import java.security.KeyStore
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.thunderbird.app.ubuntutouch.ui.ComposerViewModel
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.core.featureflag.FeatureFlagProvider
import net.thunderbird.core.featureflag.FeatureFlagResult
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class SmtpDataCancellationTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `cancel after DATA without final acknowledgement persists uncertain and cannot blindly resend`() = runTest {
        val previousMime = BinaryTempFileBody.getTempDirectory()
        BinaryTempFileBody.setTempDirectory(directory.newFolder("mime"))
        try {
            DataStallServer().use { server ->
                MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
                    checkCancellation(database, server, this)
                }
            }
        } finally {
            BinaryTempFileBody.setTempDirectory(previousMime)
        }
    }

    private val recorder = RecordingLogger()

    private fun privacyLogger() = recorder.logger

    private suspend fun checkCancellation(database: MailDatabase, server: DataStallServer, scope: TestScope) {
        val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
        val settings = fixtureImap("localhost", server.port, ConnectionSecurity.SSL_TLS_REQUIRED)
        val account = fixtureAccount(manager, "Fixture", settings)
        val stores = UtMessageStoreProvider(directory.root.toPath(), TestLogger())
        val engine = buildUtSharedSync(
            ut = manager,
            stores = stores,
            database = database,
            sockets = JvmTrustedSocketFactory(systemTrustManager(server.trust)),
            oauth = null,
            logger = privacyLogger(),
            featureFlags = FeatureFlagProvider { FeatureFlagResult.Disabled },
            newMail = NewMailNotifier { _, _, _ -> },
        )
        val store = OutgoingMailStore(database)
        val draft = store.create(account.id)
        store.save(account.id, draft.id, "recipient@example.invalid", "Cancellation fixture", "Controlled body")
        val testSubject = ComposerViewModel(
            manager,
            store,
            SharedComposerOutbox(engine, store, manager, ComposerDraftMirror(database, engine)),
            scope.backgroundScope,
        )
        testSubject.event(ComposerEvent.Account(account.id))
        testSubject.state.first { !it.busy }
        testSubject.event(ComposerEvent.Open(draft.id))
        testSubject.state.first { !it.busy }
        testSubject.event(ComposerEvent.Queue)
        scope.runCurrent()
        check(server.receivedData.await(10, TimeUnit.SECONDS)) {
            "SMTP did not reach the DATA terminator: ${testSubject.state.value.notice} " +
                "${testSubject.state.value.selected?.error} ${recorder.dump()}"
        }
        val cancelledAt = System.nanoTime()
        testSubject.event(ComposerEvent.Cancel)
        assertThat(testSubject.state.value.busy).isTrue()
        testSubject.state.first { !it.busy }
        check(System.nanoTime() - cancelledAt < TimeUnit.SECONDS.toNanos(3)) {
            "Cancellation did not interrupt the wait"
        }
        assertThat(testSubject.state.value.selected?.state).isEqualTo(OutgoingState.UNCERTAIN)
        assertThat(testSubject.state.value.selected?.hasUncertainAttempt).isEqualTo(true)
        assertThat(testSubject.state.value.canCancel).isFalse()
        testSubject.event(ComposerEvent.Send)
        testSubject.state.first { !it.busy }
        assertThat(testSubject.state.value.selected?.state).isEqualTo(OutgoingState.UNCERTAIN)
        recorder.assertNoneContain("Controlled body")
        engine.close()
        stores.close()
    }
}

/** A real TLS/SMTP peer that reads DATA but withholds its final response. It does not forward or log mail. */
private class DataStallServer : AutoCloseable {
    private val material = Files.createTempDirectory("smtp-cancel-tls-")
    private val release = CountDownLatch(1)
    val receivedData = CountDownLatch(1)
    val trust: KeyStore
    private val server: SSLServerSocket
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile private var peer: Socket? = null
    val port: Int get() = server.localPort

    init {
        val keys = material.resolve("server.p12")
        val process = ProcessBuilder(
            "${System.getProperty("java.home")}/bin/keytool", "-genkeypair", "-alias", "server", "-keyalg", "RSA",
            "-keysize", "2048", "-validity", "2", "-dname", "CN=localhost", "-ext", "SAN=dns:localhost",
            "-storetype", "PKCS12", "-keystore", keys.toString(),
            "-storepass", PASSWORD, "-keypass", PASSWORD, "-noprompt",
        ).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        check(process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0)
        val keyStore = KeyStore.getInstance("PKCS12").apply {
            Files.newInputStream(keys).use { load(it, PASSWORD.toCharArray()) }
        }
        trust = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("fixture", keyStore.getCertificate("server"))
        }
        val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore, PASSWORD.toCharArray())
        }
        val context = SSLContext.getInstance("TLS").apply { init(managers.keyManagers, null, null) }
        server = context.serverSocketFactory.createServerSocket(
            0,
            1,
            InetAddress.getLoopbackAddress(),
        ) as SSLServerSocket
        server.soTimeout = 10000
        executor.submit { serve() }
    }

    private fun serve() {
        server.accept().use { socket ->
            peer = socket
            socket.soTimeout = 10000
            val input = socket.getInputStream().bufferedReader(Charsets.UTF_8)
            val output = socket.getOutputStream().bufferedWriter(Charsets.UTF_8)
            fun reply(value: String) {
                output.write("$value\r\n")
                output.flush()
            }
            fun expect(prefix: String) {
                check(input.readLine()?.startsWith(prefix) == true) { "Unexpected SMTP command" }
            }
            reply("220 controlled fixture")
            expect("EHLO")
            reply("250-controlled fixture\r\n250 AUTH PLAIN")
            expect("AUTH PLAIN")
            reply("235 Authentication successful")
            expect("MAIL FROM:")
            reply("250 OK")
            expect("RCPT TO:")
            reply("250 OK")
            expect("DATA")
            reply("354 Send message")
            while (checkNotNull(input.readLine()) != ".") { /* Consume fixture without logging content. */ }
            receivedData.countDown()
            check(release.await(15, TimeUnit.SECONDS))
        }
    }

    override fun close() {
        release.countDown()
        peer?.close()
        server.close()
        executor.shutdownNow()
        check(executor.awaitTermination(5, TimeUnit.SECONDS))
        check(material.toFile().deleteRecursively())
    }

    private companion object {
        const val PASSWORD = "controlled-test-password"
    }
}
