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

    @Volatile private var offline = false
    private val flaky by lazy {
        RecordingSockets(JvmTrustedSocketFactory(systemTrustManager(trustedCertificates))) {
            if (offline) throw java.io.IOException("offline fixture")
        }
    }

    @Before
    fun setupAccount() {
        server.purgeEmailFromAllMailboxes()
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

    private fun legacyPendingFlags(): Long =
        database.query("SELECT COUNT(*) FROM pending_flags WHERE account=?", account.id.toString()) {
            getLong(0)
        }.single()

    private fun repository(shared: UtSharedSync) =
        PersistentLiveMailRepository(database, stores, shared = shared, accounts = accounts)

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
    fun `load more grows the visible limit past the first hundred messages`() {
        repeat(UT_FOLDER_VISIBLE_LIMIT + 20) { deliver("Message $it", "Body") }
        val testSubject = repository(engine())
        testSubject.refresh(account.id, "INBOX")
        assertThat(testSubject.messages(account.id, "INBOX").size).isEqualTo(UT_FOLDER_VISIBLE_LIMIT)
        assertThat(testSubject.hasMoreMessages(account.id, "INBOX")).isTrue()
        testSubject.loadMore(account.id, "INBOX", MailOperation())
        assertThat(testSubject.messages(account.id, "INBOX").size).isEqualTo(UT_FOLDER_VISIBLE_LIMIT + 20)
        assertThat(testSubject.hasMoreMessages(account.id, "INBOX")).isFalse()
    }

    @Test
    fun `a sync that stops while downloading a moved window keeps the messages it already had`() {
        repeat(UT_FOLDER_VISIBLE_LIMIT) { deliver("Old $it", "Body") }
        val testSubject = repository(engine())
        testSubject.refresh(account.id, "INBOX")
        assertThat(testSubject.messages(account.id, "INBOX").size).isEqualTo(UT_FOLDER_VISIBLE_LIMIT)
        // More new mail than the visible limit: none of the cached messages is in the server's newest window now.
        repeat(UT_FOLDER_VISIBLE_LIMIT) { deliver("New $it", "Body") }

        // Message bodies cannot be written, so the sync stops part way through downloading the new window.
        BinaryTempFileBody.setTempDirectory(directory.newFile("not-a-directory"))
        runCatching { testSubject.refresh(account.id, "INBOX") }
        BinaryTempFileBody.setTempDirectory(directory.newFolder("mime-again"))

        val kept = testSubject.messages(account.id, "INBOX").map { it.subject }
        assertThat(kept.size).isEqualTo(UT_FOLDER_VISIBLE_LIMIT)
        assertThat(kept.all { it.startsWith("Old ") }).isTrue()

        // The next completed sync moves the cache to the new window.
        testSubject.refresh(account.id, "INBOX")
        val synced = testSubject.messages(account.id, "INBOX").map { it.subject }
        assertThat(synced.size).isEqualTo(UT_FOLDER_VISIBLE_LIMIT)
        assertThat(synced.all { it.startsWith("New ") }).isTrue()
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
        failsWith<MailOperationCancelledException> { operation.flush() }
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
    fun `a queued flag is dropped when the mailbox was replaced and applied while it still holds`() {
        deliver("Live", "Body")
        val shared = engine()
        val testSubject = repository(shared)
        testSubject.refresh(account.id, "INBOX")
        val uid = testSubject.messages(account.id, "INBOX").single().id
        testSubject.changeFlag(account.id, "INBOX", uid, Flag.SEEN, true)
        // At once, locally; nothing has reached the server and the change is queued with the controller.
        assertThat(testSubject.messages(account.id, "INBOX").single().unread).isFalse()
        assertThat(testSubject.pendingFlags(account.id)).isEqualTo(1)
        withOracleInbox { folder ->
            assertThat(folder.messages.none { it.isSet(jakarta.mail.Flags.Flag.SEEN) }).isTrue()
        }
        val stored = checkNotNull(StoreMailReads(stores).uidValidity(account.id, "INBOX"))
        setStoredValidity(stored + 1)
        shared.begin(account.id).use { operation -> assertThat(operation.flush()).isTrue() }
        // The command was dropped, not sent.
        assertThat(testSubject.pendingFlags(account.id)).isEqualTo(0)
        withOracleInbox { folder ->
            assertThat(folder.messages.none { it.isSet(jakarta.mail.Flags.Flag.SEEN) }).isTrue()
        }
        setStoredValidity(stored)
        testSubject.changeFlag(account.id, "INBOX", uid, Flag.FLAGGED, true)
        shared.begin(account.id).use { operation -> assertThat(operation.flush()).isTrue() }
        withOracleInbox { folder ->
            assertThat(folder.messages.single().isSet(jakarta.mail.Flags.Flag.FLAGGED)).isTrue()
        }
    }

    @Test
    fun `mark all read applies locally at once and is sent with the next connection`() {
        deliver("One", "Body")
        deliver("Two", "Body")
        val testSubject = repository(engine())
        testSubject.refresh(account.id, "INBOX")
        assertThat(testSubject.markAllRead(account.id, "INBOX")).isEqualTo(2)
        assertThat(testSubject.messages(account.id, "INBOX").none { it.unread }).isTrue()
        withOracleFolder("INBOX") { folder ->
            assertThat(folder.messages.none { it.isSet(jakarta.mail.Flags.Flag.SEEN) }).isTrue()
        }
        testSubject.refresh(account.id, "INBOX")
        assertThat(testSubject.pendingFlags(account.id)).isEqualTo(0)
        withOracleFolder("INBOX") { folder ->
            assertThat(folder.messages.all { it.isSet(jakarta.mail.Flags.Flag.SEEN) }).isTrue()
        }
    }

    @Test
    fun `a queued flag survives a restart of the engine and is sent after it`() {
        deliver("Restart", "Body")
        val first = engine()
        val before = repository(first)
        before.refresh(account.id, "INBOX")
        val uid = before.messages(account.id, "INBOX").single().id
        before.changeFlag(account.id, "INBOX", uid, Flag.FLAGGED, true)
        first.close()
        engines.remove(first)
        val after = repository(engine())
        assertThat(after.pendingFlags(account.id)).isEqualTo(1)
        assertThat(after.messages(account.id, "INBOX").single().starred).isTrue()
        after.refresh(account.id, "INBOX")
        assertThat(after.pendingFlags(account.id)).isEqualTo(0)
        withOracleFolder("INBOX") { folder ->
            assertThat(folder.messages.single().isSet(jakarta.mail.Flags.Flag.FLAGGED)).isTrue()
        }
    }

    @Test
    fun `delete files into Trash locally at once and on the server with the next connection`() {
        deliver("Doomed", "Body")
        val testSubject = repository(engine(flaky))
        prepareFolders(testSubject)
        val key = MailMessageKey(account.id, "INBOX", testSubject.messages(account.id, "INBOX").single().id)
        val result = withNoConnection { testSubject.refile(listOf(key), "Trash", MailOperation(), RefileKind.DELETE) }
        assertThat(result).isEqualTo(RefileResult(pending = 1, engineQueued = true))
        assertThat(testSubject.messages(account.id, "INBOX")).isEmpty()
        assertThat(testSubject.messages(account.id, "Trash").map { it.subject }).isEqualTo(listOf("Doomed"))
        assertThat(serverSubjects("INBOX")).isEqualTo(listOf("Doomed"))
        testSubject.refresh(account.id, "INBOX")
        assertThat(serverSubjects("INBOX")).isEmpty()
        assertThat(serverSubjects("Trash")).isEqualTo(listOf("Doomed"))
        assertThat(testSubject.pendingFlags(account.id)).isEqualTo(0)
        assertThat(testSubject.messages(account.id, "Trash").map { it.subject }).isEqualTo(listOf("Doomed"))
    }

    @Test
    fun `archive and spam go to the account's own special folders`() {
        deliver("Keep", "Body")
        deliver("Junk", "Body")
        val testSubject = repository(engine())
        prepareFolders(testSubject)
        val byName = testSubject.messages(account.id, "INBOX").associateBy { it.subject }
        val archived = testSubject.refile(
            listOf(MailMessageKey(account.id, "INBOX", byName.getValue("Keep").id)),
            "Archive",
            MailOperation(),
            RefileKind.ARCHIVE,
        )
        val spam = testSubject.refile(
            listOf(MailMessageKey(account.id, "INBOX", byName.getValue("Junk").id)),
            "Spam",
            MailOperation(),
            RefileKind.SPAM,
        )
        assertThat(archived).isEqualTo(RefileResult(moved = 1))
        assertThat(spam).isEqualTo(RefileResult(moved = 1))
        assertThat(serverSubjects("Archive")).isEqualTo(listOf("Keep"))
        assertThat(serverSubjects("Spam")).isEqualTo(listOf("Junk"))
        assertThat(serverSubjects("INBOX")).isEmpty()
    }

    @Test
    fun `delete is refused when the target is not the account's Trash`() {
        deliver("Stay", "Body")
        val testSubject = repository(engine())
        prepareFolders(testSubject)
        val key = MailMessageKey(account.id, "INBOX", testSubject.messages(account.id, "INBOX").single().id)
        failsWith<IllegalStateException> {
            testSubject.refile(listOf(key), "Archive", MailOperation(), RefileKind.DELETE)
        }
        assertThat(testSubject.messages(account.id, "INBOX").size).isEqualTo(1)
    }

    @Test
    fun `empty trash clears the cache at once and the server once the mailbox is the one that was read`() {
        val testSubject = repository(engine())
        prepareFolders(testSubject)
        putOnServer("Trash", "Old one")
        putOnServer("Trash", "Old two")
        testSubject.refresh(account.id, "Trash")
        assertThat(testSubject.messages(account.id, "Trash").size).isEqualTo(2)
        testSubject.emptyFolder(account.id, "Trash", MailOperation())
        assertThat(testSubject.messages(account.id, "Trash")).isEmpty()
        assertThat(serverSubjects("Trash")).isEmpty()
        assertThat(testSubject.pendingFlags(account.id)).isEqualTo(0)
    }

    @Test
    fun `empty is refused before the folder has synced and for folders that are not Trash or Spam`() {
        val testSubject = repository(engine())
        prepareFolders(testSubject)
        putOnServer("Trash", "Unseen")
        failsWith<IllegalStateException> { testSubject.emptyFolder(account.id, "Trash", MailOperation()) }
        failsWith<IllegalStateException> { testSubject.emptyFolder(account.id, "INBOX", MailOperation()) }
        assertThat(serverSubjects("Trash")).isEqualTo(listOf("Unseen"))
    }

    @Test
    fun `empty leaves the server alone when the mailbox was replaced after it was read`() {
        val testSubject = repository(engine())
        prepareFolders(testSubject)
        putOnServer("Trash", "Precious")
        testSubject.refresh(account.id, "Trash")
        setStoredValidity(checkNotNull(StoreMailReads(stores).uidValidity(account.id, "Trash")) + 1, "Trash")
        testSubject.emptyFolder(account.id, "Trash", MailOperation())
        assertThat(serverSubjects("Trash")).isEqualTo(listOf("Precious"))
        assertThat(testSubject.pendingFlags(account.id)).isEqualTo(0)
    }

    @Test
    fun `download fetches the whole message through the engine`() {
        deliver("Whole", "Complete body")
        val testSubject = repository(engine())
        testSubject.refresh(account.id, "INBOX")
        val uid = testSubject.messages(account.id, "INBOX").single().id
        testSubject.download(account.id, "INBOX", uid, MailOperation())
        assertThat(testSubject.content(account.id, "INBOX", uid).complete).isTrue()
    }

    @Test
    fun `server search stores the matches the cache lacked and lists them with the local search`() {
        deliver("Alpha needle", "Held already")
        deliver("Unrelated", "Nothing")
        val testSubject = repository(engine())
        testSubject.refresh(account.id, "INBOX")
        deliver("Beta needle", "Only on the server")
        assertThat(testSubject.canSearchOnServer(account.id)).isTrue()
        assertThat(
            testSubject.search(account.id, "INBOX", "needle") {
            }.map { it.subject },
        ).isEqualTo(listOf("Alpha needle"))

        testSubject.searchOnServer(account.id, "INBOX", "needle", MailOperation())

        val found = testSubject.search(account.id, "INBOX", "needle") {}.map { it.subject }
        assertThat(found.toSet()).isEqualTo(setOf("Alpha needle", "Beta needle"))
    }

    @Test
    fun `server search is read only on the server and queues nothing`() {
        deliver("Alpha needle", "Held already")
        val testSubject = repository(engine())
        testSubject.refresh(account.id, "INBOX")
        deliver("Beta needle", "Only on the server")
        val before = serverState()

        testSubject.searchOnServer(account.id, "INBOX", "needle", MailOperation())

        assertThat(serverState()).isEqualTo(before)
        assertThat(testSubject.pendingFlags(account.id)).isEqualTo(0)
        val result = testSubject.syncQueuedFlags(listOf(account.id), MailOperation())
        assertThat(result.failedFolders).isEqualTo(0)
        assertThat(serverState()).isEqualTo(before)
        // Opening a result may download it, as Thunderbird does; that still does not touch a flag.
        val beta = testSubject.search(account.id, "INBOX", "Beta") {}.single()
        testSubject.download(account.id, "INBOX", beta.id, MailOperation())
        assertThat(testSubject.content(account.id, "INBOX", beta.id).complete).isTrue()
        assertThat(serverState()).isEqualTo(before)
    }

    @Test
    fun `server search reports the engine failure and leaves the cache alone`() {
        deliver("Alpha needle", "Held already")
        val good = repository(engine())
        good.refresh(account.id, "INBOX")
        val sockets = RecordingSockets(JvmTrustedSocketFactory(systemTrustManager(trustedCertificates))) {
            throw java.io.IOException("unreachable fixture")
        }
        val testSubject = repository(engine(sockets))
        failsWith<Exception> { testSubject.searchOnServer(account.id, "INBOX", "needle", MailOperation()) }
        assertThat(
            testSubject.search(account.id, "INBOX", "needle") {
            }.map { it.subject },
        ).isEqualTo(listOf("Alpha needle"))
        assertThat(testSubject.pendingFlags(account.id)).isEqualTo(0)
    }

    @Test
    fun `the old journals are handed to the controller exactly once`() {
        deliver("Journaled", "Body")
        deliver("Moved", "Body")
        // Cache and journals as the earlier UT session path left them.
        prepareFoldersOnServer()
        val byName = syncedInbox(withArchive = true)
        legacyFlagRow(byName.getValue("Journaled"))
        assertThat(legacyPendingFlags()).isEqualTo(1L)
        val journal = MailMoveStore(database, stores)
        journal.enqueue(MailMessageKey(account.id, "INBOX", byName.getValue("Moved")), "Archive")
        val testSubject = repository(engine())
        assertThat(testSubject.pendingFlags(account.id) >= 2).isTrue()
        // The journals are empty, the controller holds the changes, nothing was applied to the server yet.
        assertThat(legacyPendingFlags()).isEqualTo(0L)
        assertThat(journal.list(account.id).filter { it.state == MailMoveState.QUEUED }).isEmpty()
        testSubject.refresh(account.id, "INBOX")
        assertThat(testSubject.pendingFlags(account.id)).isEqualTo(0)
        assertThat(serverSubjects("Archive")).isEqualTo(listOf("Moved"))
        withOracleFolder("INBOX") { folder ->
            assertThat(
                folder.messages.single {
                    it.subject == "Journaled"
                }.isSet(jakarta.mail.Flags.Flag.SEEN),
            ).isTrue()
        }
        // A second start (and a second repository) hands nothing over and applies nothing twice.
        val again = repository(engine())
        assertThat(again.pendingFlags(account.id)).isEqualTo(0)
        again.refresh(account.id, "INBOX")
        assertThat(serverSubjects("Archive")).isEqualTo(listOf("Moved"))
    }

    @Test
    fun `a journal entry from another mailbox generation is kept for review, not handed over`() {
        deliver("Stale", "Body")
        legacyFlagRow(syncedInbox().getValue("Stale"))
        setStoredValidity(checkNotNull(StoreMailReads(stores).uidValidity(account.id, "INBOX")) + 1)
        val testSubject = repository(engine())
        assertThat(testSubject.pendingFlags(account.id)).isEqualTo(0)
        assertThat(legacyPendingFlags()).isEqualTo(1L)
    }

    /** Every folder of the server with each message's subject and flags: what a read-only search must not change. */
    private fun serverState(): List<String> {
        val state = mutableListOf<String>()
        withOracleStore { store ->
            store.defaultFolder.list("*").map { it.fullName }.sorted().forEach { name ->
                val folder = store.getFolder(name)
                if (folder.type and jakarta.mail.Folder.HOLDS_MESSAGES == 0) return@forEach
                folder.open(jakarta.mail.Folder.READ_ONLY)
                try {
                    folder.messages.forEach { state += "$name|${it.subject}|${it.flags}" }
                } finally {
                    folder.close(false)
                }
            }
        }
        return state
    }

    /** Downloads the INBOX (and Archive) through the engine alone, so no legacy row is handed over yet. */
    private fun syncedInbox(withArchive: Boolean = false): Map<String, String> {
        engine().begin(account.id).use {
            it.refreshFolders()
            it.sync("INBOX")
            if (withArchive) it.sync("Archive")
        }
        val reads = StoreMailReads(stores)
        return reads.uids(account.id, "INBOX").associateBy { checkNotNull(reads.subject(account.id, "INBOX", it)) }
    }

    /** A queued flag as the earlier session path kept it. */
    private fun legacyFlagRow(uid: String) = database.execute(
        "INSERT INTO pending_flags(account,folder,uid,flag,enabled,uid_validity) VALUES(?,'INBOX',?,'SEEN',1,?)",
        account.id.toString(),
        uid,
        checkNotNull(StoreMailReads(stores).uidValidity(account.id, "INBOX")),
    )

    private fun setStoredValidity(value: Long, folder: String = "INBOX") {
        stores.backendStorage(account.id).getFolder(folder).setFolderExtraNumber("imapUidValidity", value)
    }

    private fun prepareFoldersOnServer() {
        withOracleStore { store ->
            for (name in listOf("Trash", "Archive", "Spam")) {
                val folder = store.getFolder(name)
                if (!folder.exists()) folder.create(jakarta.mail.Folder.HOLDS_MESSAGES)
            }
        }
    }

    /** Creates the special folders on the server, loads them into the cache and makes them the account's roles. */
    private fun prepareFolders(repository: PersistentLiveMailRepository) {
        prepareFoldersOnServer()
        repository.refresh(account.id, "INBOX")
        val roles = MailFolderRoleStore(database, stores)
        roles.configure(account, MailFolderRole.TRASH, "Trash")
        roles.configure(account, MailFolderRole.ARCHIVE, "Archive")
        roles.configure(account, MailFolderRole.SPAM, "Spam")
    }

    private fun putOnServer(folderName: String, subject: String) {
        withOracleStore { store ->
            val folder = store.getFolder(folderName)
            val message = JakartaMessage(
                JakartaSession.getInstance(Properties()),
                (
                    "From: $EMAIL\r\nTo: $EMAIL\r\nSubject: $subject\r\n" +
                        "Message-ID: <${UUID.randomUUID()}@example.invalid>\r\n" +
                        "Content-Type: text/plain; charset=utf-8\r\n\r\nBody\r\n"
                    ).byteInputStream(),
            )
            folder.appendMessages(arrayOf(message))
        }
    }

    private fun serverSubjects(folderName: String): List<String> {
        var subjects = emptyList<String>()
        withOracleFolder(folderName) { folder ->
            subjects = folder.messages.filterNot { it.isSet(jakarta.mail.Flags.Flag.DELETED) }.map { it.subject }
        }
        return subjects
    }

    /** Runs [block] with every new connection refused, as when the phone is offline. */
    private fun <T> withNoConnection(block: () -> T): T {
        offline = true
        try {
            return block()
        } finally {
            offline = false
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

    private fun withOracleInbox(block: (jakarta.mail.Folder) -> Unit) = withOracleFolder("INBOX", block)

    private fun withOracleFolder(name: String, block: (jakarta.mail.Folder) -> Unit) = withOracleStore { store ->
        val folder = store.getFolder(name)
        folder.open(jakarta.mail.Folder.READ_WRITE)
        try {
            block(folder)
        } finally {
            folder.close(false)
        }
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

private inline fun <reified T : Throwable> failsWith(block: () -> Any?): T {
    val result = runCatching(block)
    assertFailure { result.getOrThrow() }.isInstanceOf<T>()
    return result.exceptionOrNull() as T
}
