package net.thunderbird.app.ubuntutouch

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isTrue
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.ssl.PlainSocketFactory
import com.fsck.k9.mail.ssl.TrustedSocketFactory
import com.fsck.k9.mail.ssl.createPlainSocket
import com.icegreen.greenmail.util.GreenMail
import com.icegreen.greenmail.util.ServerSetup
import java.net.Socket
import java.security.KeyStore
import java.util.Properties
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import net.thunderbird.components.core.logging.DefaultLogger
import net.thunderbird.components.core.logging.LogEvent
import net.thunderbird.components.core.logging.LogLevel
import net.thunderbird.components.core.logging.LogSink
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.core.featureflag.FeatureFlagProvider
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

/** The shared Thunderbird [com.fsck.k9.controller.MessagingController] against a real IMAP server. */
class SharedSyncCutoverTest {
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
    private val arrivals = mutableListOf<Int>()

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
    }

    @After
    fun tearDown() {
        engines.forEach { it.close() }
        stores.close()
        database.close()
        BinaryTempFileBody.setTempDirectory(previousMimeDirectory)
    }

    private fun engine(
        sockets: TrustedSocketFactory = JvmTrustedSocketFactory(systemTrustManager(trustedCertificates)),
    ): UtSharedSync = buildUtSharedSync(
        ut = accounts,
        stores = stores,
        database = database,
        sockets = sockets,
        oauth = null,
        logger = logger,
        featureFlags = FeatureFlagProvider { net.thunderbird.core.featureflag.FeatureFlagResult.Disabled },
        newMail = NewMailNotifier { _, _, count -> arrivals += count },
    ).also { engines += it }

    private fun repository(shared: UtSharedSync?) = PersistentLiveMailRepository(
        database,
        ForegroundMailSessionFactory(
            accounts,
            database,
            JvmTrustedSocketFactory(systemTrustManager(trustedCertificates)),
            logger,
            directory.root.toPath().resolve("mime"),
            stores = stores,
        ),
        stores,
        shared = shared,
    )

    @Test
    fun `switch on refresh downloads server messages through the shared controller`() {
        deliver("First", "First body")
        deliver("Second", "Second body")
        val testSubject = repository(engine())
        testSubject.refresh(account.id, "INBOX")
        val subjects = testSubject.messages(account.id, "INBOX").map { it.subject }
        assertThat(subjects.toSet()).isEqualTo(setOf("First", "Second"))
        val uid = testSubject.messages(account.id, "INBOX").first().id
        assertThat(testSubject.content(account.id, "INBOX", uid).body.isNotBlank()).isTrue()
        // The cache is bound to the connection exactly as the UT session does.
        val binding = stores.backendStorage(account.id).getFolder("INBOX").getFolderExtraString(CACHE_BINDING_KEY)
        assertThat(binding == null).isFalse()
    }

    @Test
    fun `switch on startup refresh fetches the inbox and announces new mail once`() {
        deliver("Startup", "Body")
        val testSubject = repository(engine())
        testSubject.refreshStartup(account.id, MailOperation())
        assertThat(testSubject.messages(account.id, "INBOX").map { it.subject }).isEqualTo(listOf("Startup"))
        // The first sync of a folder is silent in the controller; later arrivals are announced.
        deliver("Later", "Body")
        testSubject.refreshStartup(account.id, MailOperation())
        assertThat(arrivals).isEqualTo(listOf(1))
    }

    @Test
    fun `switch on queued flags reach the server and the queue empties`() {
        deliver("Actions", "Body")
        val testSubject = repository(engine())
        testSubject.refresh(account.id, "INBOX")
        val uid = testSubject.messages(account.id, "INBOX").single().id
        testSubject.changeFlag(account.id, "INBOX", uid, Flag.SEEN, true)
        testSubject.changeFlag(account.id, "INBOX", uid, Flag.FLAGGED, true)
        assertThat(testSubject.pendingFlags(account.id)).isEqualTo(2)
        val result = testSubject.syncQueuedFlags(listOf(account.id), MailOperation())
        assertThat(result.failedFolders).isEqualTo(0)
        assertThat(testSubject.pendingFlags(account.id)).isEqualTo(0)
        withOracleInbox { folder ->
            assertThat(folder.messages.single().isSet(jakarta.mail.Flags.Flag.SEEN)).isTrue()
            assertThat(folder.messages.single().isSet(jakarta.mail.Flags.Flag.FLAGGED)).isTrue()
        }
        assertThat(testSubject.content(account.id, "INBOX", uid).summary.starred).isTrue()
    }

    @Test
    fun `switch on keeps a queued flag whose mailbox generation changed`() {
        deliver("Reused", "Body")
        val testSubject = repository(engine())
        testSubject.refresh(account.id, "INBOX")
        val uid = testSubject.messages(account.id, "INBOX").single().id
        testSubject.changeFlag(account.id, "INBOX", uid, Flag.SEEN, true)
        // The action was queued against a mailbox generation the server no longer reports.
        database.execute(
            "UPDATE pending_flags SET uid_validity = uid_validity + 1 WHERE account = ?",
            account.id.toString(),
        )
        testSubject.refresh(account.id, "INBOX")
        assertThat(testSubject.pendingFlags(account.id)).isEqualTo(1)
        withOracleInbox { folder ->
            assertThat(folder.messages.all { !it.isSet(jakarta.mail.Flags.Flag.SEEN) }).isTrue()
        }
    }

    @Test
    fun `switch on syncs as many messages as the account visible limit when a folder has no limit of its own`() {
        val testSubject = repository(engine())
        testSubject.refresh(account.id, "INBOX")
        // A folder with no limit of its own falls back to the sync default, which comes from the account setting.
        stores.database(account.id).execute(false) { db -> db.execSQL("UPDATE folders SET visible_limit = -1") }
        repeat(30) { deliver("Message $it", "Body") }
        testSubject.refresh(account.id, "INBOX")
        assertThat(testSubject.messages(account.id, "INBOX").size).isEqualTo(30)
    }

    @Test
    fun `cancelling the operation while connecting closes the engine's connections and stops the sync`() {
        deliver("Cancelled", "Body")
        val operation = MailOperation()
        val sockets = RecordingSockets(JvmTrustedSocketFactory(systemTrustManager(trustedCertificates))) {
            operation.close()
        }
        val testSubject = repository(engine(sockets))
        failsWith<Exception> { testSubject.refresh(account.id, "INBOX", operation) }
        assertThat(sockets.created.isNotEmpty()).isTrue()
        assertThat(sockets.created.all { it.isClosed }).isTrue()
        assertThat(testSubject.messages(account.id, "INBOX")).isEmpty()
    }

    @Test
    fun `an operation cancelled before it starts never connects`() {
        val operation = MailOperation().apply { close() }
        val sockets = RecordingSockets(JvmTrustedSocketFactory(systemTrustManager(trustedCertificates)))
        val testSubject = repository(engine(sockets))
        failsWith<MailOperationCancelledException> { testSubject.refresh(account.id, "INBOX", operation) }
        assertThat(sockets.created).isEmpty()
    }

    @Test
    fun `removing the account during a sync retires the operation and closes its connections`() {
        deliver("Removed", "Body")
        val sockets = RecordingSockets(JvmTrustedSocketFactory(systemTrustManager(trustedCertificates))) {
            if (account.id in accounts.findAll().map { it.id }) accounts.delete(account.id)
        }
        val testSubject = repository(engine(sockets))
        failsWith<Exception> { testSubject.refresh(account.id, "INBOX", MailOperation()) }
        assertThat(sockets.created.all { it.isClosed }).isTrue()
    }

    @Test
    fun `an operation retired by account removal cannot continue and the account cannot be reopened`() {
        val shared = engine()
        val operation = shared.begin(account.id)
        accounts.delete(account.id)
        failsWith<MailOperationCancelledException> { operation.ensureActive() }
        operation.close()
        failsWith<IllegalStateException> { shared.begin(account.id) }
    }

    @Test
    fun `an account removed before the sync starts is neither contacted nor written back to`() {
        deliver("Gone", "Body")
        val sockets = RecordingSockets(JvmTrustedSocketFactory(systemTrustManager(trustedCertificates)))
        val shared = engine(sockets)
        val operation = shared.begin(account.id)
        accounts.delete(account.id)
        failsWith<MailOperationCancelledException> { operation.sync("INBOX") }
        failsWith<MailOperationCancelledException> { operation.applyFlag("INBOX", "1", Flag.SEEN, true, 1L) }
        operation.close()
        assertThat(sockets.created).isEmpty()
    }

    @Test
    fun `a failed folder list refresh reaches the caller as the connection error`() {
        val sockets = RecordingSockets(JvmTrustedSocketFactory(systemTrustManager(trustedCertificates))) {
            throw java.io.IOException("unreachable fixture")
        }
        val testSubject = repository(engine(sockets))
        val failure = failsWith<Exception> { testSubject.refresh(account.id, "INBOX") }
        val messages = generateSequence<Throwable>(failure) { it.cause }.mapNotNull { it.message }.toList()
        assertThat(messages.any { "unreachable fixture" in it }).isTrue()
    }

    @Test
    fun `a flag is refused when the server's live UIDVALIDITY differs from the one it was queued against`() {
        deliver("Live", "Body")
        val shared = engine()
        val testSubject = repository(shared)
        testSubject.refresh(account.id, "INBOX")
        val uid = testSubject.messages(account.id, "INBOX").single().id
        testSubject.changeFlag(account.id, "INBOX", uid, Flag.SEEN, true)
        val queued = PendingFlagStore(database, stores).list(account.id).single()
        shared.begin(account.id).use { operation ->
            val failure = failsWith<IllegalStateException> {
                operation.applyFlag("INBOX", uid, Flag.SEEN, true, queued.uidValidity + 1)
            }
            assertThat(failure.message).isEqualTo("Mailbox identity changed; action retained for review")
            withOracleInbox { folder ->
                assertThat(folder.messages.all { !it.isSet(jakarta.mail.Flags.Flag.SEEN) }).isTrue()
            }
            operation.applyFlag("INBOX", uid, Flag.SEEN, true, queued.uidValidity)
        }
        withOracleInbox { folder ->
            assertThat(folder.messages.single().isSet(jakarta.mail.Flags.Flag.SEEN)).isTrue()
        }
    }

    @Test
    fun `a folder without a new-mail baseline stays silent even if the engine has synced it before`() {
        deliver("First", "Body")
        val testSubject = repository(engine())
        testSubject.refreshStartup(account.id, MailOperation())
        // The UT session's record that the folder has synced is gone, so the next sync is a first.
        stores.database(account.id).execute(false) { db ->
            db.execSQL("DELETE FROM folder_extra_values WHERE name = ?", arrayOf("utNewMailBaseline"))
        }
        deliver("Second", "Body")
        testSubject.refreshStartup(account.id, MailOperation())
        assertThat(arrivals).isEmpty()
        deliver("Third", "Body")
        testSubject.refreshStartup(account.id, MailOperation())
        assertThat(arrivals).isEqualTo(listOf(1))
    }

    @Test
    fun `switch off keeps the UT session path and never builds the engine`() {
        deliver("Actions", "Body")
        val testSubject = repository(null)
        testSubject.refresh(account.id, "INBOX")
        val uid = testSubject.messages(account.id, "INBOX").single().id
        testSubject.changeFlag(account.id, "INBOX", uid, Flag.SEEN, true)
        testSubject.refresh(account.id, "INBOX")
        assertThat(testSubject.pendingFlags(account.id)).isEqualTo(0)
        withOracleInbox { folder ->
            assertThat(folder.messages.single().isSet(jakarta.mail.Flags.Flag.SEEN)).isTrue()
        }
        assertThat(engines.isEmpty()).isTrue()
        assertThat(sharedSyncEnabled(stored = true) { null }).isTrue()
        assertThat(sharedSyncEnabled(stored = false) { null }).isFalse()
        assertThat(sharedSyncEnabled(stored = false) { "1" }).isTrue()
        assertThat(sharedSyncEnabled(stored = true) { "0" }).isFalse()
    }

    /** Records every socket the engine opens; [onCreate] runs as each is created. */
    private class RecordingSockets(
        private val delegate: TrustedSocketFactory,
        private val onCreate: () -> Unit = {},
    ) : TrustedSocketFactory, PlainSocketFactory {
        val created = CopyOnWriteArrayList<Socket>()

        override fun createPlainSocket(): Socket = record(delegate.createPlainSocket())

        override fun createSocket(socket: Socket?, host: String, port: Int, clientCertificateAlias: String?): Socket =
            record(delegate.createSocket(socket, host, port, clientCertificateAlias))

        private fun record(socket: Socket): Socket {
            created += socket
            onCreate()
            return socket
        }
    }

    private fun deliver(subject: String, body: String) {
        val message = JakartaMessage(
            JakartaSession.getInstance(Properties()),
            (
                "From: $EMAIL\r\nTo: $EMAIL\r\nSubject: $subject\r\n" +
                    "Message-ID: <${UUID.randomUUID()}@example.invalid>\r\n" +
                    "Content-Type: text/plain; charset=utf-8\r\n\r\n$body\r\n"
                ).byteInputStream(),
        )
        server.userManager.getUser("fixture").deliver(message)
    }

    private fun withOracleInbox(block: (jakarta.mail.Folder) -> Unit) {
        val context = javax.net.ssl.SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(systemTrustManager(trustedCertificates)), null)
        }
        val properties = Properties().apply {
            put("mail.imaps.ssl.socketFactory", context.socketFactory)
            put("mail.imaps.ssl.checkserveridentity", "true")
        }
        JakartaSession.getInstance(properties).getStore("imaps").use { store ->
            store.connect("localhost", server.imaps.port, "fixture", PASSWORD)
            val folder = store.getFolder("INBOX")
            folder.open(jakarta.mail.Folder.READ_WRITE)
            try {
                block(folder)
            } finally {
                folder.close(false)
            }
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

private inline fun <reified T : Throwable> failsWith(block: () -> Any?): T {
    val result = runCatching(block)
    assertFailure { result.getOrThrow() }.isInstanceOf<T>()
    return result.exceptionOrNull() as T
}
