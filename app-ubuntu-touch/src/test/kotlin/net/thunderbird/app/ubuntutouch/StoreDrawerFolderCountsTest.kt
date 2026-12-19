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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StoreDrawerFolderCountsTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `the store counts unread per folder and an empty store lists nothing`() = runTest {
        BinaryTempFileBody.setTempDirectory(directory.root)
        val account = AccountIdFactory.create()
        UtMessageStoreProvider(directory.root.toPath(), TestLogger()).use { stores ->
            val testSubject = StoreDrawerFolderCounts(stores)
            assertThat(testSubject.folders(account)).isEmpty()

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
            inbox.setMessageFlag("3", Flag.FLAGGED, true)
            inbox.setMessageFlag("4", Flag.FLAGGED, true)
            val archive = storage.getFolder("Archive")
            archive.saveMessage(
                MimeMessage().apply {
                    uid = "9"
                    setHeader("Subject", "s")
                },
                MessageDownloadState.FULL,
            )
            archive.setMessageFlag("9", Flag.SEEN, true)
            archive.setMessageFlag("9", Flag.FLAGGED, true)

            // Thunderbird's display order: Inbox first, then the special folders, then the rest by name.
            assertThat(testSubject.folders(account)).containsExactly(
                // Starred counts skip deleted messages: uid 3 is flagged and deleted, so only uid 4 counts.
                DrawerFolderCount(MailFolder("INBOX", "Inbox"), 2, starred = 1),
                DrawerFolderCount(MailFolder("Archive", "Archive"), 0, starred = 1),
                DrawerFolderCount(MailFolder("Sent", "Sent"), 0),
                DrawerFolderCount(MailFolder("Alpha", "Alpha"), 0),
            )
        }
    }
}
