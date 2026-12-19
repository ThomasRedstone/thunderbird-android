package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.internet.MimeMessage
import com.fsck.k9.mail.internet.MimeUtility
import com.icegreen.greenmail.util.GreenMail
import com.icegreen.greenmail.util.ServerSetup
import java.util.Properties
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.core.featureflag.FeatureFlagProvider
import net.thunderbird.core.featureflag.FeatureFlagResult
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StartTlsIntegrationTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `required STARTTLS upgrades before authentication and supports receiving and sending`() {
        val previous = BinaryTempFileBody.getTempDirectory()
        BinaryTempFileBody.setTempDirectory(directory.newFolder("mime"))
        val server = GreenMail(
            arrayOf(
                ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_IMAP),
                ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_SMTP),
            ),
        )
        server.start()
        server.setUser("fixture@example.invalid", "fixture", "fixture")
        server.setUser("recipient@example.invalid", "recipient", "fixture")
        val incoming = jakarta.mail.internet.MimeMessage(
            jakarta.mail.Session.getInstance(Properties()),
            (
                "From: sender@example.invalid\r\nTo: fixture@example.invalid\r\n" +
                    "Subject: Received over STARTTLS\r\nContent-Type: text/plain; charset=utf-8\r\n\r\nIncoming body λ\r\n"
                )
                .byteInputStream(),
        )
        server.userManager.getUser("fixture").deliver(incoming)
        try {
            val tls = StartTlsMaterial(directory.root.toPath())
            StartTlsGateway(true, server.imap.port, tls.context).use { imap ->
                StartTlsGateway(false, server.smtp.port, tls.context).use { smtp ->
                    checkMail(server, tls, imap, smtp)
                }
            }
        } finally {
            server.stop()
            BinaryTempFileBody.setTempDirectory(previous)
        }
    }

    private fun checkMail(server: GreenMail, tls: StartTlsMaterial, imap: StartTlsGateway, smtp: StartTlsGateway) {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
            val stores = UtMessageStoreProvider(directory.root.toPath(), TestLogger())
            val settings = fixtureImap("localhost", imap.port, ConnectionSecurity.STARTTLS_REQUIRED)
            val account = fixtureAccount(manager, "Fixture", settings, settings.copy(type = "smtp", port = smtp.port))
            val recorder = RecordingLogger()
            val testSubject = buildUtSharedSync(
                ut = manager,
                stores = stores,
                database = database,
                sockets = JvmTrustedSocketFactory(systemTrustManager(tls.trust)),
                oauth = null,
                logger = recorder.logger,
                featureFlags = FeatureFlagProvider { FeatureFlagResult.Disabled },
                newMail = NewMailNotifier { _, _, _ -> },
            )
            testSubject.begin(account.id).use { it.refreshFolders() }
            val seed =
                ResponseSeed(to = "recipient@example.invalid", subject = "STARTTLS fixture", body = "Controlled body")
            val notice = sendFixtureMail(testSubject, database, stores, manager, account, seed)
            check(notice.orEmpty().startsWith("Sent")) { "$notice ${recorder.dump()}" }
            assertThat(server.waitForIncomingEmail(5000, 2)).isTrue()
            testSubject.begin(account.id).use { it.sync("INBOX") }
            testSubject.close()
            val uid = stores.backendStorage(account.id).getFolder("INBOX").getMessageServerIds().single()
            stores.withStoredMessage(account.id, "INBOX", uid) { received ->
                assertThat(received.subject).isEqualTo("Received over STARTTLS")
                val body = MimeUtility.findFirstPartByMimeType(received, "text/plain")
                assertThat(engineMessageExtractor.getTextFromPart(body).trim()).isEqualTo("Incoming body λ")
            }
            val sent = server.receivedMessages.single { it.subject == "STARTTLS fixture" }
            assertThat(sent.subject).isEqualTo("STARTTLS fixture")
            assertThat(sent.content.toString().trim()).isEqualTo("Controlled body")
            assertThat(sent.allRecipients.single().toString())
                .isEqualTo("recipient@example.invalid")
            assertThat(imap.upgrades.get() >= 2).isTrue()
            // One send is one SMTP connection; the settings check is the account wizard's and has its own tests.
            assertThat(smtp.upgrades.get() >= 1).isTrue()
            recorder.assertNoneContain("Controlled body", "Incoming body")
            stores.close()
        }
    }
}
