package net.thunderbird.app.ubuntutouch

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.hasSize
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.ssl.PlainSocketFactory
import com.fsck.k9.mail.ssl.TrustedSocketFactory
import com.fsck.k9.mail.ssl.createPlainSocket
import com.fsck.k9.message.DraftIdentityHeader
import com.fsck.k9.message.DraftMessageFormat
import com.icegreen.greenmail.util.GreenMail
import com.icegreen.greenmail.util.ServerSetup
import java.net.Socket
import java.security.KeyStore
import java.util.Properties
import java.util.UUID
import net.thunderbird.components.core.logging.DefaultLogger
import net.thunderbird.components.core.logging.LogEvent
import net.thunderbird.components.core.logging.LogLevel
import net.thunderbird.components.core.logging.LogSink
import net.thunderbird.core.android.account.Identity
import net.thunderbird.core.android.account.QuoteStyle
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.core.featureflag.FeatureFlagProvider
import net.thunderbird.core.featureflag.FeatureFlagResult
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.message.composer.response.DraftContentReader
import org.junit.After
import org.junit.AfterClass
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import jakarta.mail.Session as JakartaSession

/** The hand-over of the old path's unsent work, with real stores and a real IMAP server. */
class LegacyWriteMigrationTest {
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

    @Volatile private var offline = false
    private val sockets by lazy {
        object : TrustedSocketFactory, PlainSocketFactory {
            private val delegate = JvmTrustedSocketFactory(systemTrustManager(trustedCertificates))
            override fun createPlainSocket(): Socket = check(delegate.createPlainSocket())
            override fun createSocket(socket: Socket?, host: String, port: Int, clientCertificateAlias: String?) =
                check(delegate.createSocket(socket, host, port, clientCertificateAlias))

            private fun check(socket: Socket): Socket {
                if (offline) throw java.io.IOException("offline fixture")
                return socket
            }
        }
    }

    @Before
    fun setupAccount() {
        server.purgeEmailFromAllMailboxes()
        // The controller's draft operations take their logger from Koin.
        val testLogger = logger
        org.koin.core.context.startKoin {
            modules(
                org.koin.dsl.module { single<net.thunderbird.components.core.logging.Logger> { testLogger } },
            )
        }
        previousMimeDirectory = BinaryTempFileBody.getTempDirectory()
        BinaryTempFileBody.setTempDirectory(directory.newFolder("mime"))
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
        withOracleStore {
            it.getFolder("Sent").takeUnless { f -> f.exists() }?.create(jakarta.mail.Folder.HOLDS_MESSAGES)
        }
    }

    @After
    fun tearDown() {
        org.koin.core.context.stopKoin()
        engines.forEach { it.close() }
        reopened.forEach { it.close() }
        stores.close()
        database.close()
        BinaryTempFileBody.setTempDirectory(previousMimeDirectory)
    }

    private val reopened = mutableListOf<UtMessageStoreProvider>()

    private fun engine(provider: UtMessageStoreProvider = stores): UtSharedSync = buildUtSharedSync(
        ut = accounts,
        stores = provider,
        database = database,
        sockets = sockets,
        oauth = null,
        logger = logger,
        featureFlags = FeatureFlagProvider { FeatureFlagResult.Disabled },
        newMail = NewMailNotifier { _, _, _ -> },
    ).also { engines += it }

    private val drafts by lazy { OutgoingMailStore(database) }

    /** An engine whose folder list is known, with [sentFolder] chosen for the Sent copy. */
    private fun ready(
        sentFolder: String = "Sent",
        provider: UtMessageStoreProvider = stores,
    ): Pair<UtSharedSync, ComposerOutbox> {
        val shared = engine(provider)
        shared.begin(account.id).use { it.refreshFolders() }
        SentCopyStore(database, provider).seed(account.id, sentFolder)
        return shared to SharedComposerOutbox(shared, drafts, accounts, ComposerDraftMirror(database, shared))
    }

    private fun migration(shared: UtSharedSync) = LegacyWriteMigration(database, stores, shared, accounts)

    private fun withDrafts(block: () -> Unit) {
        withOracleStore {
            it.getFolder("Drafts").takeUnless { f -> f.exists() }?.create(jakarta.mail.Folder.HOLDS_MESSAGES)
        }
        block()
    }

    private fun linked(id: String): Boolean = database.query(
        "SELECT 1 FROM draft_mirror WHERE account=? AND outgoing=?",
        account.id.toString(),
        id,
    ) { getLong(0) }.isNotEmpty()

    @Test
    fun `drafts written before mirroring are copied to Drafts, kept as rows, and a re-run does nothing`() = withDrafts {
        val (shared, _) = ready()
        MailFolderRoleStore(database, stores).seed(account, MailFolderRole.DRAFTS, "Drafts")
        val first = drafts.create(account.id, ResponseSeed(to = RECIPIENT, subject = "Plan", body = "First"))
        val second = drafts.create(account.id, ResponseSeed(subject = "Bare", body = "Second"))
        val testSubject = migration(shared)

        assertThat(testSubject.migrateDrafts(account.id)).isEqualTo(2)

        assertThat(localDrafts()).isEqualTo(2)
        assertThat(remoteDrafts().sorted()).isEqualTo(listOf("Bare", "Plan"))
        // The edit buffers are untouched and now linked to their Drafts copies.
        assertThat(drafts.list(account.id).map { it.id }.toSet()).isEqualTo(setOf(first.id, second.id))
        assertThat(drafts.get(account.id, first.id).body).isEqualTo("First")
        assertThat(linked(first.id)).isEqualTo(true)
        assertThat(linked(second.id)).isEqualTo(true)

        // A second run, and a fresh instance after a restart, copy nothing and add nothing.
        assertThat(testSubject.migrateDrafts(account.id)).isEqualTo(0)
        assertThat(migration(shared).migrateDrafts(account.id)).isEqualTo(0)
        assertThat(localDrafts()).isEqualTo(2)
        assertThat(remoteDrafts()).hasSize(2)
    }

    @Test
    fun `a draft that is already in Drafts is not copied again`() = withDrafts {
        val (shared, outbox) = ready()
        MailFolderRoleStore(database, stores).seed(account, MailFolderRole.DRAFTS, "Drafts")
        val draft = drafts.create(account.id, ResponseSeed(to = RECIPIENT, subject = "Plan", body = "Text"))
        assertThat(outbox.saveDraftCopy(account, draft.id, null)).isEqualTo(true)

        assertThat(migration(shared).migrateDrafts(account.id)).isEqualTo(0)
        assertThat(localDrafts()).isEqualTo(1)
    }

    @Test
    fun `without a Drafts folder every draft stays as it was and the copy happens once the folder is known`() {
        val (shared, _) = ready()
        val draft = drafts.create(account.id, ResponseSeed(to = RECIPIENT, subject = "Plan", body = "Text"))
        val testSubject = migration(shared)

        assertThat(testSubject.migrateDrafts(account.id)).isEqualTo(0)
        assertThat(drafts.get(account.id, draft.id).subject).isEqualTo("Plan")
        assertThat(linked(draft.id)).isEqualTo(false)

        withDrafts {
            shared.begin(account.id).use { it.refreshFolders() }
            MailFolderRoleStore(database, stores).seed(account, MailFolderRole.DRAFTS, "Drafts")
            assertThat(testSubject.migrateDrafts(account.id)).isEqualTo(1)
        }
        assertThat(linked(draft.id)).isEqualTo(true)
    }

    @Test
    fun `a draft that cannot be stored is left intact, unmarked, and copied on a later run`() = withDrafts {
        val (shared, _) = ready()
        // The role points at a folder the store does not have, so the controller cannot file the draft there.
        MailFolderRoleStore(database, stores).seed(account, MailFolderRole.DRAFTS, "Not there")
        val draft = drafts.create(account.id, ResponseSeed(to = RECIPIENT, subject = "Plan", body = "Text"))
        val testSubject = migration(shared)

        val failed = runCatching { testSubject.migrateDrafts(account.id) }

        assertThat(failed.getOrDefault(0)).isEqualTo(0)
        assertThat(linked(draft.id)).isEqualTo(false)
        assertThat(drafts.get(account.id, draft.id).body).isEqualTo("Text")
        assertThat(remoteDrafts()).isEmpty()

        MailFolderRoleStore(database, stores).seed(account, MailFolderRole.DRAFTS, "Drafts")
        assertThat(testSubject.migrateDrafts(account.id)).isEqualTo(1)
        assertThat(linked(draft.id)).isEqualTo(true)
        assertThat(drafts.get(account.id, draft.id).body).isEqualTo("Text")
    }

    @Test
    fun `queued flag changes are handed to the controller once and the journal row goes`() {
        val (shared, _) = ready()
        deliverToInbox("Flagged later")
        shared.begin(account.id).use { it.sync("INBOX") }
        val uid = StoreMailReads(stores).uids(account.id, "INBOX").single()
        val validity = checkNotNull(StoreMailReads(stores).uidValidity(account.id, "INBOX"))
        database.execute(
            "INSERT INTO pending_flags(account,folder,uid,flag,enabled,uid_validity) VALUES(?,?,?,?,?,?)",
            account.id.toString(),
            "INBOX",
            uid,
            "FLAGGED",
            1,
            validity,
        )
        // A row for a mailbox generation that no longer exists is left for review, not applied.
        database.execute(
            "INSERT INTO pending_flags(account,folder,uid,flag,enabled,uid_validity) VALUES(?,?,?,?,?,?)",
            account.id.toString(),
            "INBOX",
            uid,
            "SEEN",
            1,
            validity + 1,
        )

        migration(shared).migrate(account.id)

        assertThat(flagRows()).isEqualTo(listOf("SEEN"))
        assertThat(StoreMailReads(stores).flags(account.id, "INBOX", uid)).contains(net.thunderbird.core.common.mail.Flag.FLAGGED)
        // The marker makes a second run (even from a new instance) a no-op.
        database.execute(
            "INSERT OR REPLACE INTO pending_flags(account,folder,uid,flag,enabled,uid_validity) VALUES(?,?,?,?,?,?)",
            account.id.toString(),
            "INBOX",
            uid,
            "SEEN",
            1,
            validity,
        )
        migration(shared).migrate(account.id)
        assertThat(flagRows()).isEqualTo(listOf("SEEN"))
        assertThat(StoreMailReads(stores).flags(account.id, "INBOX", uid).contains(net.thunderbird.core.common.mail.Flag.SEEN))
            .isEqualTo(false)
    }

    @Test
    fun `a queued move is handed to the controller, a submitted one and a copy stay for review`() {
        withOracleStore { it.getFolder("Filed").takeUnless { f -> f.exists() }?.create(jakarta.mail.Folder.HOLDS_MESSAGES) }
        val (shared, _) = ready()
        deliverToInbox("Move me")
        deliverToInbox("Copy me")
        shared.begin(account.id).use {
            it.sync("INBOX")
            it.sync("Filed")
        }
        val reads = StoreMailReads(stores)
        val (moveUid, copyUid) = reads.uids(account.id, "INBOX").sortedBy { it.toLong() }
        val validity = checkNotNull(reads.uidValidity(account.id, "INBOX"))
        val targetValidity = checkNotNull(reads.uidValidity(account.id, "Filed"))
        fun journal(id: String, uid: String, state: String, kind: String) = database.execute(
            "INSERT INTO mail_moves(id,account,source,uid,target,source_validity,target_validity,state,kind) " +
                "VALUES(?,?,?,?,?,?,?,?,?)",
            id, account.id.toString(), "INBOX", uid, "Filed", validity, targetValidity, state, kind,
        )
        journal("queued-move", moveUid, "QUEUED", "MOVE")
        journal("queued-copy", copyUid, "QUEUED", "COPY")

        migration(shared).migrate(account.id)

        val left = database.query("SELECT id FROM mail_moves WHERE account=?", account.id.toString()) { getText(0) }
        assertThat(left).isEqualTo(listOf("queued-copy"))
        assertThat(reads.uids(account.id, "INBOX")).isEqualTo(setOf(copyUid))
    }

    private fun flagRows(): List<String> = database.query(
        "SELECT flag FROM pending_flags WHERE account=? ORDER BY id",
        account.id.toString(),
    ) { getText(0) }

    private fun deliverToInbox(subject: String) {
        val message = jakarta.mail.internet.MimeMessage(
            JakartaSession.getInstance(Properties()),
            (
                "From: $EMAIL\r\nTo: $EMAIL\r\nSubject: $subject\r\n" +
                    "Message-ID: <${UUID.randomUUID()}@example.invalid>\r\n" +
                    "Content-Type: text/plain; charset=utf-8\r\n\r\nBody\r\n"
                ).byteInputStream(),
        )
        server.userManager.getUser("fixture").deliver(message)
    }

    private fun localDrafts(): Int {
        val folder = checkNotNull(stores.get(account.id).getFolderId("Drafts"))
        return stores.get(account.id).getMessageCount(folder)
    }

    private fun remoteDrafts(): List<String> {
        var subjects = emptyList<String>()
        withOracleStore { store ->
            val folder = store.getFolder("Drafts")
            folder.open(jakarta.mail.Folder.READ_ONLY)
            subjects = folder.messages.filterNot { it.isSet(jakarta.mail.Flags.Flag.DELETED) }.map { it.subject }
            folder.close(false)
        }
        return subjects
    }

    /** What reached the recipient (not the Sent copy filed in the sender's own mailbox). */
    private fun delivered(): List<String> {
        val user = server.managers.userManager.getUserByEmail(RECIPIENT)
        return server.managers.imapHostManager.getInbox(user).messages.map { it.mimeMessage.subject }
    }

    private fun sentCopies(): Int {
        var count = 0
        withOracleStore { store ->
            val folder = store.getFolder("Sent")
            folder.open(jakarta.mail.Folder.READ_ONLY)
            count = folder.messageCount
            folder.close(false)
        }
        return count
    }

    private fun withOracleStore(block: (jakarta.mail.Store) -> Unit) {
        val context = javax.net.ssl.SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(systemTrustManager(trustedCertificates)), null)
        }
        val properties = Properties().apply {
            put("mail.imaps.ssl.socketFactory", context.socketFactory)
            put("mail.imaps.ssl.checkserveridentity", "true")
        }
        JakartaSession.getInstance(properties).getStore("imaps").use { store ->
            store.connect("localhost", server.imaps.port, "fixture", PASSWORD)
            block(store)
        }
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
        private const val RECIPIENT = "recipient@example.invalid"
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
            server.setUser(RECIPIENT, "recipient", PASSWORD)
        }

        @AfterClass
        @JvmStatic
        fun stopControlledServer() {
            if (::server.isInitialized) server.stop()
        }
    }
}
