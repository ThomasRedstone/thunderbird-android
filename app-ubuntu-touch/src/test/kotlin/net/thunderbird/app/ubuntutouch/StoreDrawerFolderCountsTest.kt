package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import com.fsck.k9.backend.api.FolderInfo
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mail.MessageDownloadState
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.internet.MimeMessage
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import net.thunderbird.feature.mail.folder.FolderType as DisplayType

class StoreDrawerFolderCountsTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `the store counts unread per folder and an empty store lists nothing`() = runTest {
        BinaryTempFileBody.setTempDirectory(directory.root)
        val account = AccountIdFactory.create()
        UtMessageStoreProvider(directory.root.toPath(), TestLogger()).use { stores ->
            assertThat(StoreDrawerFolderCounts(stores).folders(account)).isEmpty()
            assertThat(StoreDrawerFolderCounts(stores).pathDelimiter(account)).isEqualTo("/")
            val outboxes = UtOutboxFolders(stores)
            // Roles come from the account's special folders, not the server's flags: Archive is plain here.
            val testSubject = StoreDrawerFolderCounts(
                stores,
                specialFolders = { mapOf(DisplayType.SENT to "Sent", DisplayType.DRAFTS to "Alpha") },
                delimiters = { "." },
                outbox = { runBlocking { outboxes.getOutboxFolderId(it) } },
            )
            assertThat(testSubject.pathDelimiter(account)).isEqualTo(".")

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

            // Thunderbird's display order: Inbox, Outbox, the special folders by name, then the rest by name.
            assertThat(testSubject.folders(account)).containsExactly(
                // Starred counts skip deleted messages: uid 3 is flagged and deleted, so only uid 4 counts.
                DrawerFolderCount(MailFolder("INBOX", "Inbox"), 2, starred = 1, type = DisplayType.INBOX),
                DrawerFolderCount(MailFolder(OUTBOX_DRAWER_FOLDER, "Outbox"), 0, type = DisplayType.OUTBOX),
                DrawerFolderCount(MailFolder("Alpha", "Alpha"), 0, type = DisplayType.DRAFTS),
                DrawerFolderCount(MailFolder("Sent", "Sent"), 0, type = DisplayType.SENT),
                DrawerFolderCount(MailFolder("Archive", "Archive"), 0, starred = 1),
            )
            // Asking again finds the same Outbox rather than making a second.
            assertThat(testSubject.folders(account).count { it.type == DisplayType.OUTBOX }).isEqualTo(1)
        }
    }
}
