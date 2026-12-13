package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import com.fsck.k9.backend.api.FolderInfo
import com.fsck.k9.mail.FolderType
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
}
