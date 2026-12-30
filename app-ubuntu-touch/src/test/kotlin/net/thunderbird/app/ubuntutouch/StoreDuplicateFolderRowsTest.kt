package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.containsExactly
import com.fsck.k9.backend.api.FolderInfo
import com.fsck.k9.mail.FolderType
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Thunderbird's `folders` table indexes `server_id` without making it unique, and its folder-list refresh only adds
 * missing server ids and removes vanished ones, so a second row for a server id, once written, is never removed. The
 * folder lists the pickers and the drawer read must still show each server folder once.
 */
class StoreDuplicateFolderRowsTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `a server folder stored twice is listed once`() {
        val account = AccountIdFactory.create()
        UtMessageStoreProvider(directory.root.toPath(), TestLogger()).use { stores ->
            val storage = stores.backendStorage(account)
            storage.createFolderUpdater().use {
                it.createFolders(
                    listOf(
                        FolderInfo("INBOX", "Inbox", FolderType.INBOX),
                        FolderInfo("Archive", "Archive", FolderType.REGULAR),
                        FolderInfo("Sent", "Sent", FolderType.REGULAR),
                    ),
                )
            }
            storage.createFolderUpdater().use {
                it.createFolders(listOf(FolderInfo("Archive", "Archive", FolderType.REGULAR)))
            }
            val reads = StoreMailReads(stores)

            assertThat(reads.folders(account).map { it.id }).containsExactly("INBOX", "Archive", "Sent")
            assertThat(reads.remoteFolders(account).map { it.serverId })
                .containsExactly("INBOX", "Archive", "Sent")
            assertThat(stores.foldersInDisplayOrder(account).map { it.second.id })
                .containsExactly("INBOX", "Archive", "Sent")
        }
    }
}
