package net.thunderbird.app.ubuntutouch

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.k9mail.legacy.mailstore.CreateFolderInfo
import app.k9mail.legacy.mailstore.FolderSettings
import app.k9mail.legacy.mailstore.SaveMessageData
import app.k9mail.legacy.message.extractors.PreviewResult
import assertk.all
import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.isSameInstanceAs
import assertk.assertions.isTrue
import assertk.assertions.prop
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mail.MessageDownloadState
import com.fsck.k9.mail.testing.message.buildMessage
import com.fsck.k9.storage.StoreSchema
import java.nio.file.Files
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.legacy.sqlite.ConnectionSQLiteDatabase
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MessageStoreProviderTest {
    @get:Rule val directory = TemporaryFolder()

    private fun provider() = UtMessageStoreProvider(directory.root.toPath(), TestLogger())

    private val folder = CreateFolderInfo(
        serverId = "INBOX",
        name = "Inbox",
        type = FolderType.INBOX,
        settings = FolderSettings(
            visibleLimit = 25,
            isVisible = true,
            isSyncEnabled = true,
            isNotificationsEnabled = false,
            isPushEnabled = false,
            inTopGroup = false,
        ),
    )

    private fun saveData() = SaveMessageData(
        message = buildMessage {
            header("Subject", "Fixture subject")
            header("Message-ID", "<fixture@example.invalid>")
            textBody("Fixture body")
        },
        subject = "Fixture subject",
        date = 1_000L,
        internalDate = 1_000L,
        downloadState = MessageDownloadState.FULL,
        attachmentCount = 0,
        previewResult = PreviewResult.text("Fixture preview"),
        encryptionType = null,
    )

    @Test
    fun `fresh store holds a folder and message that survive a reopen`() {
        val account = AccountIdFactory.create()
        val first = provider()
        val store = first.get(account)
        assertThat(first.get(account)).isSameInstanceAs(store)

        val folderId = store.createFolders(listOf(folder)).single()
        store.saveRemoteMessage(folderId, "uid1", saveData())
        assertThat(store.getMessageServerIds(folderId)).isEqualTo(setOf("uid1"))
        first.close()

        val second = provider()
        val reopened = second.get(account)
        assertThat(reopened.getFolderId("INBOX")).isEqualTo(folderId)
        assertThat(reopened.getMessageServerIds(folderId)).isEqualTo(setOf("uid1"))
        second.close()
    }

    @Test
    fun `accounts get separate databases and a private attachment directory`() {
        val one = AccountIdFactory.create()
        val two = AccountIdFactory.create()
        provider().use {
            val store = it.get(one)
            it.get(two)
            store.createFolders(listOf(folder))
            assertThat(it.get(two).getFolderId("INBOX")).isEqualTo(null)
        }
        val root = directory.root.toPath().resolve("thunderbird-store")
        assertThat(Files.exists(root.resolve("$one.db"))).isTrue()
        assertThat(Files.exists(root.resolve("$two.db"))).isTrue()
        assertThat(Files.isDirectory(root.resolve("$one-attachments"))).isTrue()
    }

    @Test
    fun `a closed account reopens with its data`() {
        val account = AccountIdFactory.create()
        provider().use {
            it.get(account).createFolders(listOf(folder))
            it.close(account)
            assertThat(it.get(account).getFolderId("INBOX")).isNotNull()
        }
    }

    @Test
    fun `a database at another version is refused and left untouched`() {
        val account = AccountIdFactory.create()
        provider().use { it.get(account) }
        val file = directory.root.toPath().resolve("thunderbird-store").resolve("$account.db")
        val connection = BundledSQLiteDriver().open(file.toString())
        ConnectionSQLiteDatabase(connection).version = StoreSchema.DB_VERSION - 1
        connection.close()

        provider().use {
            assertFailure { it.get(account) }.isInstanceOf<MessageStoreVersionException>().all {
                prop(MessageStoreVersionException::found).isEqualTo(StoreSchema.DB_VERSION - 1)
                prop(MessageStoreVersionException::expected).isEqualTo(StoreSchema.DB_VERSION)
            }
        }
        val check = BundledSQLiteDriver().open(file.toString())
        assertThat(ConnectionSQLiteDatabase(check).version).isEqualTo(StoreSchema.DB_VERSION - 1)
        check.close()
    }
}
