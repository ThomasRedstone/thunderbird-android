package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import com.fsck.k9.backend.api.FolderInfo
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mail.MessageDownloadState
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.internet.MimeMessage
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.message.MessageId
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The UT app opens its SQLite files from several threads at once: sync writes, moves and list reads on the account's
 * message store, and each screen opening or closing its own model against `mail.sqlite`. None of that may fail.
 */
class StorageStressTest {
    @get:Rule val directory = TemporaryFolder()
    private val account = AccountIdFactory.create()
    private val pool = Executors.newFixedThreadPool(THREADS)
    private var previousTempDirectory: java.io.File? = null

    @Before fun redirectTemp() {
        previousTempDirectory = BinaryTempFileBody.getTempDirectory()
        BinaryTempFileBody.setTempDirectory(directory.root)
    }

    @After fun restore() {
        pool.shutdownNow()
        BinaryTempFileBody.setTempDirectory(previousTempDirectory)
    }

    @Test
    fun `sync writes, moves and list reads on one account store never fail`() {
        UtMessageStoreProvider(directory.root.toPath(), silentEngineLogger).use { stores ->
            seedFolders(stores)
            val store = stores.get(account)
            val inbox = checkNotNull(store.getFolderId("INBOX"))
            val archive = checkNotNull(store.getFolderId("Archive"))
            val written = AtomicInteger()
            val moved = AtomicInteger()
            // Moving a row id that another mover already moved copies its placeholder (upstream moveMessage
            // semantics); the app moves through MessagingController instead, so each id is claimed once here.
            val claimed = ConcurrentHashMap.newKeySet<MessageId>()
            val tasks = buildList {
                repeat(WRITERS) { writer ->
                    add { repeat(MESSAGES) { saveInbox(stores, "w$writer-$it").also { written.incrementAndGet() } } }
                }
                repeat(MOVERS) {
                    add {
                        repeat(MESSAGES * 2) {
                            val serverId = store.getMessageServerIds(inbox).firstOrNull() ?: return@repeat
                            val id = store.getMessageId(inbox, serverId) ?: return@repeat
                            if (!claimed.add(id)) return@repeat
                            store.moveMessage(id, archive)
                            moved.incrementAndGet()
                        }
                    }
                }
                repeat(READERS) {
                    add {
                        repeat(MESSAGES * 4) {
                            store.getMessageCount(inbox)
                            store.getMessageServerIds(archive)
                            store.getUnreadMessageCount(inbox)
                        }
                    }
                }
            }

            assertThat(runAll(tasks)).isEmpty()
            assertThat(store.getMessageCount(inbox) + store.getMessageCount(archive)).isEqualTo(written.get())
        }
    }

    @Test
    fun `opening the account store from many threads yields one working store`() {
        UtMessageStoreProvider(directory.root.toPath(), silentEngineLogger).use { stores ->
            val failures = runAll(List(THREADS * 4) { { stores.get(account).getFolders(false) { _ -> Unit } } })

            assertThat(failures).isEmpty()
        }
    }

    @Test
    fun `models opened and closed again while another thread writes never fail`() {
        val path = directory.root.toPath().resolve("mail.sqlite")
        MailDatabase(path).use { shared ->
            shared.execute("CREATE TABLE IF NOT EXISTS stress(id INTEGER PRIMARY KEY, v TEXT)")
            val writer: () -> Unit = {
                repeat(WRITES) { n ->
                    shared.transaction {
                        shared.execute("INSERT INTO stress(v) VALUES (?)", "w$n")
                        shared.execute("UPDATE stress SET v = v || 'x' WHERE id = ?", n.toLong() + 1)
                    }
                }
            }
            // Each screen opens its own mail.sqlite connection while the writer holds transactions open.
            val opener: () -> Unit = {
                repeat(REOPENS) { MailDatabase(path).use { it.query("SELECT count(*) FROM stress") { getLong(0) } } }
            }
            val failures = runAll(listOf(writer, writer) + List(THREADS - 2) { opener })

            assertThat(failures).isEmpty()
            assertThat(shared.query("SELECT count(*) FROM stress") { getLong(0) }.single()).isEqualTo(2L * WRITES)
        }
    }

    @Test
    fun `account store provider closed and rebuilt while another provider reads never fails`() {
        UtMessageStoreProvider(directory.root.toPath(), silentEngineLogger).use { seeding -> seedFolders(seeding) }
        val failures = runAll(
            List(THREADS) {
                {
                    repeat(REOPENS) {
                        UtMessageStoreProvider(directory.root.toPath(), silentEngineLogger).use { stores ->
                            stores.get(account).getFolders(false) { _ -> Unit }
                        }
                    }
                }
            },
        )

        assertThat(failures).isEmpty()
    }

    private fun seedFolders(stores: UtMessageStoreProvider) {
        stores.backendStorage(account).createFolderUpdater().use {
            it.createFolders(
                listOf(
                    FolderInfo("INBOX", "Inbox", FolderType.INBOX),
                    FolderInfo("Archive", "Archive", FolderType.ARCHIVE),
                ),
            )
        }
    }

    private fun saveInbox(stores: UtMessageStoreProvider, subject: String) = runBlocking {
        stores.backendStorage(account).getFolder("INBOX").saveMessage(
            MimeMessage.parseMimeMessage(
                "From: Alice <alice@example.invalid>\r\nSubject: $subject\r\n\r\nbody $subject".byteInputStream(),
                true,
                silentEngineLogger,
            ).apply { uid = subject },
            MessageDownloadState.FULL,
        )
    }

    /** Runs every task at once on its own thread; returns what they threw. */
    private fun runAll(tasks: List<() -> Unit>): List<Throwable> {
        val start = CountDownLatch(1)
        val futures = tasks.map { task ->
            pool.submit(
                Callable {
                    start.await()
                    task()
                },
            )
        }
        start.countDown()
        return futures.mapNotNull {
            try {
                it.get(DEADLINE_SECONDS, TimeUnit.SECONDS)
                null
            } catch (@Suppress("TooGenericExceptionCaught") e: Throwable) {
                e.cause ?: e
            }
        }
    }

    private companion object {
        const val THREADS = 8
        const val WRITERS = 2
        const val MOVERS = 2
        const val READERS = 3
        const val MESSAGES = 80
        const val WRITES = 400
        const val REOPENS = 60
        const val DEADLINE_SECONDS = 120L
    }
}
