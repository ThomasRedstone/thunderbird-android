package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.Multipart
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.internet.MimeMessage
import java.util.UUID
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OutgoingAttachmentStoreTest {
    @get:Rule val directory = TemporaryFolder()
    private var previousMimeDirectory: java.io.File? = null

    @Before
    fun prepareMimeDirectory() {
        previousMimeDirectory = BinaryTempFileBody.getTempDirectory()
        BinaryTempFileBody.setTempDirectory(directory.newFolder("mime"))
    }

    @After
    fun restoreMimeDirectory() = BinaryTempFileBody.setTempDirectory(previousMimeDirectory)

    @Test
    fun `attachments are frozen into a multipart mixed message with the text first`() = withStore { store, account ->
        val draft = store.create(account.id)
        store.save(account.id, draft.id, "recipient@example.invalid", "With file", "See attached")
        val bytes = ByteArray(300) { (it * 7).toByte() }
        store.attach(account.id, draft.id, "report.pdf", "Application/PDF", bytes)
        store.attach(account.id, draft.id, "notes.txt", "text/plain", "hello".toByteArray())

        val message = built(store, account, draft.id)

        assertThat(message.mimeType).isEqualTo("multipart/mixed")
        val parts = (message.body as Multipart).bodyParts
        assertThat(parts.size).isEqualTo(3)
        assertThat(parts[0].mimeType).isEqualTo("text/plain")
        assertThat(parts[1].mimeType).isEqualTo("application/pdf")
        assertThat(parts[1].getHeader("Content-Disposition").single()).contains("filename=report.pdf")
        assertThat(parts[1].getHeader("Content-Transfer-Encoding").single()).isEqualTo("base64")
        assertThat(
            java.util.Base64.getMimeDecoder().decode(parts[1].body.inputStream.readBytes()).toList(),
        ).isEqualTo(bytes.toList())
        assertThat(
            String(java.util.Base64.getMimeDecoder().decode(parts[2].body.inputStream.readBytes())),
        ).isEqualTo("hello")
    }

    @Test
    fun `a draft without attachments is still a single text part`() = withStore { store, account ->
        val draft = store.create(account.id)
        store.save(account.id, draft.id, "recipient@example.invalid", "Plain", "Body")
        val message = built(store, account, draft.id)
        assertThat(message.mimeType).isEqualTo("text/plain")
    }

    @Test
    fun `file names and types from other apps are cleaned`() = withStore { store, account ->
        val draft = store.create(account.id)
        val path = store.attach(account.id, draft.id, "../../etc/pass\r\nwd", "not a type", byteArrayOf(1))
        assertThat(path.name).isEqualTo("passwd")
        assertThat(path.mimeType).isEqualTo("application/octet-stream")
        assertThat(store.attach(account.id, draft.id, "///", "image/png", byteArrayOf(1)).name).isEqualTo("attachment")
        assertThat(path.toString().contains("passwd")).isFalse()
    }

    @Test
    fun `limits refuse empty files too many files and oversized totals`() = withStore { store, account ->
        val draft = store.create(account.id)
        assertThat(runCatching { store.attach(account.id, draft.id, "a", "text/plain", ByteArray(0)) }.isFailure)
            .isTrue()
        repeat(20) { store.attach(account.id, draft.id, "f$it", "text/plain", byteArrayOf(1)) }
        assertThat(runCatching { store.attach(account.id, draft.id, "x", "text/plain", byteArrayOf(1)) }.isFailure)
            .isTrue()
        val big = store.create(account.id)
        store.attach(account.id, big.id, "one", "application/zip", ByteArray(20 * 1024 * 1024))
        assertThat(
            runCatching {
                store.attach(account.id, big.id, "two", "application/zip", ByteArray(6 * 1024 * 1024))
            }.isFailure,
        ).isTrue()
    }

    @Test
    fun `attachments can be removed while drafting and not once the row is frozen`() = withStore { store, account ->
        val draft = store.create(account.id)
        store.save(account.id, draft.id, "recipient@example.invalid", "S", "B")
        val first = store.attach(account.id, draft.id, "a.txt", "text/plain", byteArrayOf(1))
        val second = store.attach(account.id, draft.id, "b.txt", "text/plain", byteArrayOf(2))
        store.removeAttachment(account.id, draft.id, first.id)
        assertThat(store.attachments(account.id, draft.id).map { it.id }).isEqualTo(listOf(second.id))
        store.legacyFreeze(databaseForTest, account, draft.id)
        assertThat(runCatching { store.removeAttachment(account.id, draft.id, second.id) }.isFailure).isTrue()
        assertThat(
            runCatching { store.attach(account.id, draft.id, "c", "text/plain", byteArrayOf(1)) }.isFailure,
        ).isTrue()
    }

    @Test
    fun `deleting a draft deletes its attachment bytes`() = withStore { store, account ->
        val draft = store.create(account.id)
        store.attach(account.id, draft.id, "a.txt", "text/plain", byteArrayOf(1))
        store.delete(account.id, draft.id)
        assertThat(
            store.databaseCount("SELECT COUNT(*) FROM outgoing_attachments"),
        ).isEqualTo(0L)
    }

    private fun OutgoingMailStore.databaseCount(sql: String): Long = databaseForTest.query(sql) { getLong(0) }.single()

    private lateinit var databaseForTest: MailDatabase

    /** The built message as the Outbox stores it: written out and parsed back. */
    private fun built(store: OutgoingMailStore, account: UtMailAccount, id: String): MimeMessage {
        val raw = java.io.ByteArrayOutputStream().also { store.build(account, id).writeTo(it) }.toByteArray()
        return MimeMessage.parseMimeMessage(raw.inputStream(), true, silentEngineLogger)
    }

    private fun withStore(block: (OutgoingMailStore, UtMailAccount) -> Unit) {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            databaseForTest = database
            val server = ServerSettings(
                "imap",
                "localhost",
                993,
                ConnectionSecurity.SSL_TLS_REQUIRED,
                AuthType.PLAIN,
                "fixture",
                null,
                null,
            )
            val account = UtMailAccount(
                AccountIdFactory.create(),
                "Fixture",
                "fixture@example.invalid",
                server,
                server.copy(type = "smtp", port = 465),
                UUID.randomUUID().toString(),
            ).also { AccountSettingsStorage(database).insert(it) }
            block(OutgoingMailStore(database), account)
        }
    }
}
