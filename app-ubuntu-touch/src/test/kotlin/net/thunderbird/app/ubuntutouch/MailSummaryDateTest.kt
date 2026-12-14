package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mail.internet.BinaryTempFileBody
import java.time.Instant
import java.util.UUID
import net.thunderbird.components.core.logging.DefaultLogger
import net.thunderbird.components.core.logging.LogEvent
import net.thunderbird.components.core.logging.LogLevel
import net.thunderbird.components.core.logging.LogSink
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MailSummaryDateTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `store projection preserves effective date for list and reader without credentials or network`() {
        val previous = BinaryTempFileBody.getTempDirectory()
        try {
            MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
                val raw = FakeCredentialStore()
                val manager = UtAccountManager(AccountSettingsStorage(database), raw)
                val id = AccountIdFactory.create()
                val server = serverSettings()
                manager.createWithPasswords(
                    UtMailAccount(
                        id,
                        "Controlled",
                        "fixture@example.invalid",
                        server,
                        server.copy(type = "smtp", port = 465),
                        UUID.randomUUID().toString(),
                    ),
                    AccountPasswords("incoming", "outgoing"),
                )
                val fixtures = StoreTestFixtures(database, directory.root)
                fixtures.syncedFolder(id, "INBOX", FolderType.INBOX, validity = 1)
                fixtures.saveMessage(
                    id,
                    "INBOX",
                    "1",
                    "From: fixture@example.invalid\r\nSubject: Cached\r\n" +
                        "Date: Tue, 27 Oct 2026 01:00:00 +0000\r\n\r\nBody",
                )
                raw.locked = true
                val logger = silentLogger()
                val testSubject = PersistentLiveMailRepository(
                    database,
                    ForegroundMailSessionFactory(
                        manager,
                        database,
                        JvmTrustedSocketFactory(),
                        logger,
                        directory.root.toPath().resolve("mime"),
                        stores = fixtures.stores,
                    ),
                    fixtures.stores,
                )
                val expected = Instant.parse("2026-10-27T01:00:00Z").toEpochMilli()
                assertThat(testSubject.messages(id, "INBOX").single().effectiveDate).isEqualTo(expected)
                assertThat(testSubject.content(id, "INBOX", "1").summary.effectiveDate).isEqualTo(expected)
                fixtures.close()
            }
        } finally {
            BinaryTempFileBody.setTempDirectory(previous)
        }
    }
    private fun serverSettings() = ServerSettings(
        "imap",
        "mail.example.invalid",
        993,
        ConnectionSecurity.SSL_TLS_REQUIRED,
        AuthType.PLAIN,
        "fixture@example.invalid",
        null,
        null,
    )

    private fun silentLogger() = DefaultLogger(object : LogSink {
        override val level = LogLevel.VERBOSE
        override fun log(event: LogEvent) = error("Cache read must not log mail data")
    })
}
