package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.internet.BinaryTempFileBody
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.core.featureflag.FeatureFlagProvider
import net.thunderbird.core.featureflag.FeatureFlagResult
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class ForegroundCancellationTest(private val incoming: Boolean, private val security: ConnectionSecurity) {
    @get:Rule val directory = TemporaryFolder()
    private val recorder = RecordingLogger()

    @Test
    fun `closing session interrupts an active socket before authentication`() {
        val previousMime = BinaryTempFileBody.getTempDirectory()
        BinaryTempFileBody.setTempDirectory(directory.newFolder("mime"))
        val executor = Executors.newSingleThreadExecutor()
        val logger = recorder.logger
        try {
            ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
                server.soTimeout = 5000
                MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
                    checkSession(database, server, logger, executor)
                }
            }
            recorder.assertNoneContain("LOGIN", "AUTH ")
        } finally {
            executor.shutdownNow()
            check(executor.awaitTermination(5, TimeUnit.SECONDS))
            BinaryTempFileBody.setTempDirectory(previousMime)
        }
    }

    private fun checkSession(database: MailDatabase, server: ServerSocket, logger: Logger, executor: ExecutorService) {
        val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
        val settings = fixtureImap(server.inetAddress.hostAddress, server.localPort, security)
        val account = fixtureAccount(manager, "Controlled fixture", settings)
        val stores = UtMessageStoreProvider(directory.root.toPath(), TestLogger())
        val engine = buildUtSharedSync(
            ut = manager,
            stores = stores,
            database = database,
            sockets = JvmTrustedSocketFactory(),
            oauth = null,
            logger = logger,
            featureFlags = FeatureFlagProvider { FeatureFlagResult.Disabled },
            newMail = NewMailNotifier { _, _, _ -> },
        )
        try {
            val drafts = OutgoingMailStore(database)
            val outbox = SharedComposerOutbox(engine, drafts, manager, ComposerDraftMirror(database, engine))
            val queued = if (incoming) {
                null
            } else {
                val draft = drafts.create(
                    account.id,
                    ResponseSeed(to = "recipient@example.invalid", subject = "Cancel fixture", body = "Body"),
                )
                outbox.queue(account, draft.id, null)
            }
            val operation = MailOperation()
            val result = executor.submit<Throwable?> {
                runCatching {
                    if (queued == null) {
                        engine.begin(account.id, operation).use { it.refreshFolders() }
                    } else {
                        // A failed send comes back as the notice shown to the user, not as an exception.
                        val notice = outbox.send(account.id, queued.id, operation, false, false)
                        check(notice == null) { "Not sent: $notice ${recorder.dump()}" }
                    }
                }.onFailure { it.printStackTrace() }.exceptionOrNull()
            }
            server.accept().use { peer ->
                // Ensure direct TLS is actually waiting for ServerHello, rather than only testing TCP close.
                if (security == ConnectionSecurity.SSL_TLS_REQUIRED) {
                    peer.soTimeout = 5000
                    check(peer.getInputStream().read() >= 0)
                }
                operation.close()
                assertThat(result.get(3, TimeUnit.SECONDS) != null).isTrue()
                if (queued != null) {
                    // Cancelling before SMTP DATA must not be classified as possible acceptance.
                    assertThat(outbox.find(account.id, queued.id)?.state).isEqualTo(OutgoingState.FAILED)
                }
            }
        } finally {
            engine.close()
            stores.close()
        }
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "incoming={0}, security={1}")
        fun cases() = listOf(
            arrayOf<Any>(true, ConnectionSecurity.SSL_TLS_REQUIRED),
            arrayOf<Any>(true, ConnectionSecurity.STARTTLS_REQUIRED),
            arrayOf<Any>(false, ConnectionSecurity.SSL_TLS_REQUIRED),
            arrayOf<Any>(false, ConnectionSecurity.STARTTLS_REQUIRED),
        )
    }
}
