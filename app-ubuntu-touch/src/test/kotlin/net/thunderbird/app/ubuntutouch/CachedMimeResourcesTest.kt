package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mail.internet.BinaryTempFileBody
import kotlinx.coroutines.test.runTest
import net.thunderbird.components.core.logging.DefaultLogger
import net.thunderbird.components.core.logging.LogEvent
import net.thunderbird.components.core.logging.LogLevel
import net.thunderbird.components.core.logging.LogSink
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CachedMimeResourcesTest {
    @get:Rule val directory = TemporaryFolder()
    private var previous: java.io.File? = null
    private val logger = DefaultLogger(object : LogSink {
        override val level = LogLevel.VERBOSE
        override fun log(event: LogEvent) = error("Cached mail must not log content")
    })

    @Before
    fun setup() {
        previous = BinaryTempFileBody.getTempDirectory()
        initializeMailRuntime(logger, directory.root.toPath())
    }

    @After
    fun cleanup() {
        BinaryTempFileBody.setTempDirectory(previous)
    }

    @Test
    fun `repeated cached summaries body search and replies release parsed body files`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            UtMessageStoreProvider(directory.root.toPath(), logger).use { stores ->
                val account = seed(database, stores)
                val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
                val sessions = ForegroundMailSessionFactory(
                    manager,
                    database,
                    JvmTrustedSocketFactory(),
                    logger,
                    directory.root.toPath(),
                    stores = stores,
                )
                val testSubject = PersistentLiveMailRepository(database, sessions, stores)
                val before = bodyFiles()
                repeat(3) {
                    assertThat(testSubject.messages(account.id, "INBOX").single().subject).isEqualTo("Resource fixture")
                    assertThat(testSubject.content(account.id, "INBOX", "1").body.trim()).isEqualTo("Body λ")
                    assertThat(testSubject.searchAccount(account.id, "body", {}).size).isEqualTo(1)
                    testSubject.respond(account.id, "INBOX", "1", ResponseMode.REPLY)
                }
                assertThat(bodyFiles()).isEqualTo(before)
                assertThat(OutgoingMailStore(database).list(account.id).size).isEqualTo(3)
            }
        }
    }

    @Test
    fun `HTML-only cached message displays inert text without remote references`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            UtMessageStoreProvider(directory.root.toPath(), logger).use { stores ->
                val account = seed(database, stores)
                val html = "From: sender@example.invalid\r\nSubject: HTML fixture\r\n" +
                    "Content-Type: text/html; charset=utf-8\r\n\r\n" +
                    "<html><body><p>Hello &amp; World</p>" +
                    "<img src='https://remote.example.invalid/pixel'>" +
                    "<script>secret-script</script><style>secret-style</style>" +
                    "<a href='https://remote.example.invalid/click'>offer</a></body></html>"
                stores.seedMessage(account.id, "1", html)
                val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
                val sessions = ForegroundMailSessionFactory(
                    manager,
                    database,
                    JvmTrustedSocketFactory(),
                    logger,
                    directory.root.toPath(),
                    stores = stores,
                )
                val content = PersistentLiveMailRepository(database, sessions, stores)
                    .content(account.id, "INBOX", "1")
                assertThat(content.body).isEqualTo("Hello & World offer")
                assertThat(content.plainText).isEqualTo(false)
                assertThat(content.complete).isEqualTo(true)
            }
        }
    }

    private fun bodyFiles() = directory.root.listFiles().orEmpty().filter { it.name.startsWith("body") }.toSet()

    private suspend fun seed(
        database: MailDatabase,
        stores: UtMessageStoreProvider,
    ): UtMailAccount {
        val id = AccountIdFactory.create()
        val settings = ServerSettings(
            "imap",
            "localhost",
            993,
            ConnectionSecurity.SSL_TLS_REQUIRED,
            AuthType.PLAIN,
            "fixture",
            null,
            null,
        )
        val account = UtMailAccount(
            id,
            "Fixture",
            "self@example.invalid",
            settings,
            settings.copy(type = "smtp"),
            id.toString(),
        )
        AccountSettingsStorage(database).insert(account)
        val content = "From: sender@example.invalid\r\nSubject: Resource fixture\r\n" +
            "Content-Type: multipart/mixed; boundary=fixture\r\n\r\n" +
            "--fixture\r\nContent-Type: text/plain; charset=utf-8\r\n" +
            "Content-Transfer-Encoding: base64\r\n\r\nQm9keSDOuw==\r\n" +
            "--fixture\r\nContent-Type: application/octet-stream\r\n" +
            "Content-Disposition: attachment; filename=fixture.bin\r\n" +
            "Content-Transfer-Encoding: base64\r\n\r\nAAECAwQF\r\n--fixture--\r\n"
        val raw = content
        stores.seedMessage(id, "1", raw)
        return account
    }
}
