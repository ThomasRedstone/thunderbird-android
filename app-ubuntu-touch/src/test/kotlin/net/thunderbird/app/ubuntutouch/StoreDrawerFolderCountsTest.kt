package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import com.fsck.k9.backend.api.FolderInfo
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mail.MessageDownloadState
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.internet.MimeMessage
import kotlinx.coroutines.test.runTest
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CachedDrawerFolderCountsTest {
    @get:Rule val directory = TemporaryFolder()
    private val database by lazy { MailDatabase(directory.root.toPath().resolve("mail.sqlite")) }

    @After fun close() = database.close()

    @Test
    fun `counts cached messages that are neither seen nor deleted, per folder`() {
        val account = AccountIdFactory.create()
        val storage = PersistentBackendStorage(database, account.toString())
        storage.createFolderUpdater().use {
            it.createFolders(
                listOf(
                    FolderInfo("INBOX", "Inbox", FolderType.INBOX),
                    FolderInfo("Archive", "Archive", FolderType.ARCHIVE),
                ),
            )
        }
        val inbox = storage.getFolder("INBOX").id
        listOf("1", "2", "3", "4").forEach {
            database.execute("INSERT INTO messages(folder,uid,mime) VALUES(?,?,?)", inbox, it, ByteArray(0))
        }
        database.execute("INSERT INTO flags(folder,uid,flag) VALUES(?,'2','SEEN')", inbox)
        database.execute("INSERT INTO flags(folder,uid,flag) VALUES(?,'3','DELETED')", inbox)
        database.execute("INSERT INTO flags(folder,uid,flag) VALUES(?,'4','FLAGGED')", inbox)

        val counts = CachedDrawerFolderCounts(database)

        assertThat(counts.folders(account)).containsExactly(
            DrawerFolderCount(MailFolder("Archive", "Archive"), 0),
            DrawerFolderCount(MailFolder("INBOX", "Inbox"), 2),
        )
        assertThat(counts.folders(AccountIdFactory.create())).isEmpty()
    }

    @Test
    fun `the store counts unread per folder and an empty store falls back to the older cache`() = runTest {
        BinaryTempFileBody.setTempDirectory(directory.root)
        val account = AccountIdFactory.create()
        val older = CachedDrawerFolderCounts(database)
        UtMessageStoreProvider(directory.root.toPath(), TestLogger()).use { stores ->
            val testSubject = StoreDrawerFolderCounts(stores, older)
            PersistentBackendStorage(database, account.toString()).createFolderUpdater().use {
                it.createFolders(listOf(FolderInfo("OLD", "Older", FolderType.INBOX)))
            }
            assertThat(testSubject.folders(account)).containsExactly(DrawerFolderCount(MailFolder("OLD", "Older"), 0))

            val storage = stores.backendStorage(account)
            storage.createFolderUpdater().use {
                it.createFolders(
                    listOf(
                        FolderInfo("INBOX", "Inbox", FolderType.INBOX),
                        FolderInfo("Archive", "Archive", FolderType.ARCHIVE),
                        FolderInfo("Alpha", "Alpha", FolderType.REGULAR),
                        FolderInfo("Sent", "Sent", FolderType.SENT),
                    ),
                )
            }
            val inbox = storage.getFolder("INBOX")
            listOf("1", "2", "3", "4").forEach {
                inbox.saveMessage(
                    MimeMessage().apply {
                        uid = it
                        setHeader("Subject", "s")
                    },
                    MessageDownloadState.FULL,
                )
            }
            inbox.setMessageFlag("2", Flag.SEEN, true)
            inbox.setMessageFlag("3", Flag.DELETED, true)
            inbox.setMessageFlag("4", Flag.FLAGGED, true)

            // Thunderbird's display order: Inbox first, then the special folders, then the rest by name.
            assertThat(testSubject.folders(account)).containsExactly(
                DrawerFolderCount(MailFolder("INBOX", "Inbox"), 2),
                DrawerFolderCount(MailFolder("Archive", "Archive"), 0),
                DrawerFolderCount(MailFolder("Sent", "Sent"), 0),
                DrawerFolderCount(MailFolder("Alpha", "Alpha"), 0),
            )
        }
    }
}
