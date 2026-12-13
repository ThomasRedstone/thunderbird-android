package com.fsck.k9.mailstore

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import com.fsck.k9.backend.api.BackendFolder
import com.fsck.k9.backend.api.FolderInfo
import com.fsck.k9.backend.api.updateFolders
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mail.MessageDownloadState
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.internet.MimeMessage
import com.fsck.k9.storage.messages.K9MessageStore
import com.fsck.k9.storage.messages.close
import com.fsck.k9.storage.messages.createDatabase
import com.fsck.k9.storage.messages.createRandomTempDirectory
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.test.runTest
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.legacy.sqlite.ConnectionSQLiteDatabase
import org.junit.After
import org.junit.Before
import org.junit.Test

/** Round trips through the store: what [K9MessageStore.loadMessage] rebuilds must serialise like what was saved. */
class MessagePartTreeBuilderTest {
    private val accountId = AccountIdFactory.create()
    private val attachmentDirectory = createRandomTempDirectory()
    private lateinit var sqliteDatabase: ConnectionSQLiteDatabase
    private lateinit var messageStore: K9MessageStore
    private lateinit var backendFolder: BackendFolder

    @Before
    fun setUp() {
        BinaryTempFileBody.setTempDirectory(attachmentDirectory)
        sqliteDatabase = createDatabase()
        messageStore = createMessageStore(sqliteDatabase, attachmentDirectory, accountId)
        val saveMessageDataCreator = createSaveMessageDataCreator()
        val backendStorage =
            K9BackendStorage(messageStore, createFolderSettingsProvider(), saveMessageDataCreator, emptyList())
        backendStorage.updateFolders {
            createFolders(listOf(FolderInfo(FOLDER, "Inbox", FolderType.INBOX)))
        }
        backendFolder = K9BackendFolder(messageStore, saveMessageDataCreator, FOLDER)
    }

    @After
    fun tearDown() {
        sqliteDatabase.close()
        attachmentDirectory.deleteRecursively()
    }

    @Test
    fun nestedMultipartWithInnerMessageAndLargeAttachment_roundTrips() = runTest {
        val large = "QUJD".repeat(6000).chunked(76).joinToString("\r\n")
        val raw = """
            |From: a@example.org
            |To: b@example.org
            |Subject: nested
            |Message-ID: <1@example.org>
            |MIME-Version: 1.0
            |Content-Type: multipart/mixed; boundary="outer"
            |
            |preamble
            |--outer
            |Content-Type: multipart/alternative; boundary="alt"
            |
            |--alt
            |Content-Type: text/plain; charset=utf-8
            |
            |plain body
            |--alt
            |Content-Type: text/html; charset=utf-8
            |
            |<p>html body</p>
            |--alt--
            |--outer
            |Content-Type: message/rfc822
            |
            |From: c@example.org
            |Subject: inner
            |Content-Type: text/plain
            |
            |inner body
            |--outer
            |Content-Type: application/octet-stream; name="big.bin"
            |Content-Transfer-Encoding: base64
            |Content-Disposition: attachment; filename="big.bin"
            |
            |$large
            |--outer--
            |epilogue
            |
        """.trimMargin().replace("\n", "\r\n")

        val message = MimeMessage.parseMimeMessage(raw.byteInputStream(), false, TestLogger()).apply {
            uid = "1"
            setFlag(Flag.SEEN, true)
        }
        val expected = MimeMessage.parseMimeMessage(raw.byteInputStream(), false, TestLogger()).serialize()
        backendFolder.saveMessage(message, MessageDownloadState.FULL)
        val folderId = checkNotNull(messageStore.getFolderId(FOLDER))

        val loaded = checkNotNull(messageStore.loadMessage(folderId, "1"))

        assertThat(loaded.serialize()).isEqualTo(expected)
        assertThat(loaded.isSet(Flag.SEEN)).isEqualTo(true)
        assertThat(loaded.isSet(Flag.X_DOWNLOADED_FULL)).isEqualTo(true)
    }

    @Test
    fun missingMessage_isNull() {
        val folderId = checkNotNull(messageStore.getFolderId(FOLDER))

        assertThat(messageStore.loadMessage(folderId, "nope")).isNull()
        assertThat(messageStore.getFolderId(FOLDER)).isNotNull()
    }

    private fun MimeMessage.serialize(): String {
        val out = ByteArrayOutputStream()
        writeTo(out)
        return out.toString(Charsets.ISO_8859_1)
    }

    private companion object {
        const val FOLDER = "inbox"
    }
}
