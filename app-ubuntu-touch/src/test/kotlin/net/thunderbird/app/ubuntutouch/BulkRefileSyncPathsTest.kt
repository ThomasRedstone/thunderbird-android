package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.icegreen.greenmail.util.GreenMail
import com.icegreen.greenmail.util.ServerSetup
import java.security.KeyStore
import java.util.Properties
import java.util.UUID
import net.thunderbird.components.core.logging.DefaultLogger
import net.thunderbird.components.core.logging.LogEvent
import net.thunderbird.components.core.logging.LogLevel
import net.thunderbird.components.core.logging.LogSink
import net.thunderbird.core.featureflag.FeatureFlagProvider
import net.thunderbird.core.featureflag.FeatureFlagResult
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.After
import org.junit.AfterClass
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import jakarta.mail.Session as JakartaSession
import jakarta.mail.internet.MimeMessage as JakartaMessage

/** Bulk delete, archive and move against GreenMail, on the legacy session path and on the shared engine path. */
class BulkRefileSyncPathsTest {
    @get:Rule val directory = TemporaryFolder()
    private lateinit var database: MailDatabase
    private lateinit var accounts: UtAccountManager
    private lateinit var account: UtMailAccount
    private var previousMimeDirectory: java.io.File? = null
    private val logger = DefaultLogger(object : LogSink {
        override val level: LogLevel = LogLevel.VERBOSE
        override fun log(event: LogEvent) = Unit
    })
    private val stores by lazy { UtMessageStoreProvider(directory.root.toPath(), logger) }
    private val engines = mutableListOf<UtSharedSync>()

    @Before
    fun setupAccount() {
        server.purgeEmailFromAllMailboxes()
        previousMimeDirectory = BinaryTempFileBody.getTempDirectory()
        database = MailDatabase(directory.root.toPath().resolve("mail.sqlite"))
        accounts = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
        account = UtMailAccount(
            AccountIdFactory.create(),
            "Controlled mailbox",
            EMAIL,
            settings("imap", server.imaps.port),
            settings("smtp", server.smtps.port),
            UUID.randomUUID().toString(),
        )
        accounts.createWithPasswords(account, AccountPasswords(PASSWORD, PASSWORD))
        listOf("Archive", "Trash", "Projects").forEach {
            runCatching { server.managers.imapHostManager.createMailbox(server.userManager.getUser("fixture"), it) }
        }
    }

    @After
    fun tearDown() {
        engines.forEach { it.close() }
        stores.close()
        database.close()
        BinaryTempFileBody.setTempDirectory(previousMimeDirectory)
    }

    private fun repository(shared: Boolean): PersistentLiveMailRepository {
        val engine = if (shared) {
            buildUtSharedSync(
                ut = accounts,
                stores = stores,
                database = database,
                sockets = JvmTrustedSocketFactory(systemTrustManager(trustedCertificates)),
                oauth = null,
                logger = logger,
                featureFlags = FeatureFlagProvider { FeatureFlagResult.Disabled },
                newMail = NewMailNotifier { _, _, _ -> },
            ).also { engines += it }
        } else {
            null
        }
        return PersistentLiveMailRepository(
            database,
            sessions(),
            stores,
            shared = engine,
            accounts = accounts,
        )
    }

    private fun sessions() = ForegroundMailSessionFactory(
        accounts,
        database,
        JvmTrustedSocketFactory(systemTrustManager(trustedCertificates)),
        logger,
        directory.root.toPath().resolve("mime"),
        stores = stores,
    )

    private fun prepared(shared: Boolean, vararg subjects: String): PersistentLiveMailRepository {
        subjects.forEach(::deliver)
        val repository = repository(shared)
        repository.refresh(account.id, "INBOX")
        // Destinations are synced first, as the single-message flow requires.
        listOf("Archive", "Trash", "Projects").forEach { repository.refresh(account.id, it) }
        return repository
    }

    private fun keysFor(repository: PersistentLiveMailRepository, vararg subjects: String) =
        repository.messages(account.id, "INBOX").filter { it.subject in subjects }
            .map { MailMessageKey(account.id, "INBOX", it.id) }

    private fun serverSubjects(folder: String): Set<String> = serverSubjectList(folder).toSet()

    private fun serverSubjectList(folder: String): List<String> {
        val context = javax.net.ssl.SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(systemTrustManager(trustedCertificates)), null)
        }
        val properties = Properties().apply {
            put("mail.imaps.ssl.socketFactory", context.socketFactory)
            put("mail.imaps.ssl.checkserveridentity", "true")
        }
        return JakartaSession.getInstance(properties).getStore("imaps").use { store ->
            store.connect("localhost", server.imaps.port, "fixture", PASSWORD)
            val mailbox = store.getFolder(folder)
            mailbox.open(jakarta.mail.Folder.READ_ONLY)
            try {
                mailbox.messages.map { it.subject }
            } finally {
                mailbox.close(false)
            }
        }
    }

    private fun bulkMove(shared: Boolean) {
        val repository = prepared(shared, "One", "Two", "Three")
        val operation = MailOperation()
        val result = repository.refile(keysFor(repository, "One", "Two"), "Projects", operation)

        assertThat(result).isEqualTo(RefileResult(moved = 2))
        assertThat(serverSubjects("INBOX")).isEqualTo(setOf("Three"))
        assertThat(serverSubjects("Projects")).isEqualTo(setOf("One", "Two"))
        assertThat(repository.messages(account.id, "INBOX").map { it.subject }).isEqualTo(listOf("Three"))
        assertThat(
            repository.messages(account.id, "Projects").map {
                it.subject
            }.toSet(),
        ).isEqualTo(setOf("One", "Two"))
        // The legacy path journals each move; the shared engine queues Thunderbird's own command and keeps no journal.
        assertThat(MailMoveStore(database, stores).list(account.id).map { it.state }.distinct())
            .isEqualTo(if (shared) emptyList() else listOf(MailMoveState.COMPLETE))
    }

    private fun bulkArchiveAndDelete(shared: Boolean) {
        val repository = prepared(shared, "Keep", "Old", "Junk")
        val roles = MailFolderRoleStore(database, stores)
        roles.configure(account, MailFolderRole.ARCHIVE, "Archive")
        roles.configure(account, MailFolderRole.TRASH, "Trash")
        assertThat(repository.refileTarget(account.id, RefileKind.ARCHIVE)).isEqualTo("Archive")
        assertThat(repository.refileTarget(account.id, RefileKind.DELETE)).isEqualTo("Trash")

        assertThat(repository.refile(keysFor(repository, "Old"), "Archive", MailOperation(), RefileKind.ARCHIVE))
            .isEqualTo(RefileResult(moved = 1))
        assertThat(repository.refile(keysFor(repository, "Junk"), "Trash", MailOperation(), RefileKind.DELETE))
            .isEqualTo(RefileResult(moved = 1))

        assertThat(serverSubjects("INBOX")).isEqualTo(setOf("Keep"))
        assertThat(serverSubjects("Archive")).isEqualTo(setOf("Old"))
        assertThat(serverSubjects("Trash")).isEqualTo(setOf("Junk"))
    }

    @Test
    fun `legacy path moves a selection to a picked folder`() = bulkMove(shared = false)

    @Test
    fun `shared engine path moves a selection to a picked folder`() = bulkMove(shared = true)

    @Test
    fun `legacy path archives and deletes into the role folders`() = bulkArchiveAndDelete(shared = false)

    @Test
    fun `shared engine path archives and deletes into the role folders`() = bulkArchiveAndDelete(shared = true)

    private fun moveScreenFiles(kind: MailMoveKind) {
        val repository = prepared(true, "One", "Two")
        val operations = PersistentMailMoveOperations(database, accounts, sessions(), stores, engines.last())
        val key = keysFor(repository, "One").single()
        val overview = operations.overview(key)
        // The controller needs no session binding: the source and every destination are usable at once.
        assertThat(overview.source?.verified).isEqualTo(true)
        assertThat(overview.destinations.all { it.ready }).isEqualTo(true)

        val result = operations.file(key, "Projects", null, kind, MailOperation())

        assertThat(result).isEqualTo(RefileResult(moved = 1))
        val expectedInbox = if (kind == MailMoveKind.COPY) listOf("One", "Two") else listOf("Two")
        assertThat(serverSubjectList("INBOX").sorted()).isEqualTo(expectedInbox)
        // As lists: a copy sent to the server twice must show.
        assertThat(serverSubjectList("Projects")).isEqualTo(listOf("One"))
        assertThat(repository.messages(account.id, "Projects").map { it.subject }).isEqualTo(listOf("One"))
        assertThat(repository.messages(account.id, "INBOX").map { it.subject }.sorted()).isEqualTo(expectedInbox)
        // Nothing is journaled: Thunderbird's pending commands carry it.
        assertThat(MailMoveStore(database, stores).list(account.id)).isEqualTo(emptyList())
    }

    @Test
    fun `move screen moves one message through the controller without a journal`() =
        moveScreenFiles(MailMoveKind.MOVE)

    @Test
    fun `move screen copies one message through the controller and keeps the original`() =
        moveScreenFiles(MailMoveKind.COPY)

    private fun deliver(subject: String) {
        val message = JakartaMessage(
            JakartaSession.getInstance(Properties()),
            (
                "From: $EMAIL\r\nTo: $EMAIL\r\nSubject: $subject\r\n" +
                    "Message-ID: <${UUID.randomUUID()}@example.invalid>\r\n" +
                    "Content-Type: text/plain; charset=utf-8\r\n\r\nBody of $subject\r\n"
                ).byteInputStream(),
        )
        server.userManager.getUser("fixture").deliver(message)
    }

    private fun settings(type: String, port: Int) = ServerSettings(
        type,
        "localhost",
        port,
        ConnectionSecurity.SSL_TLS_REQUIRED,
        AuthType.PLAIN,
        "fixture",
        null,
        null,
    )

    companion object {
        private const val EMAIL = "fixture@example.invalid"
        private const val PASSWORD = "fixture-password"
        private lateinit var server: GreenMail
        private lateinit var trustedCertificates: KeyStore

        @BeforeClass
        @JvmStatic
        fun startControlledServer() {
            trustedCertificates = ControlledTlsFixture.trust
            server = GreenMail(
                arrayOf(
                    ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_IMAPS),
                    ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_SMTPS),
                ),
            )
            server.start()
            server.setUser(EMAIL, "fixture", PASSWORD)
        }

        @AfterClass
        @JvmStatic
        fun stopControlledServer() {
            if (::server.isInitialized) server.stop()
        }
    }
}
