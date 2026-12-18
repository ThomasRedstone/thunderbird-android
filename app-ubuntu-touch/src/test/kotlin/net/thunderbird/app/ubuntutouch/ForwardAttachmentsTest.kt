package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mail.internet.BinaryTempFileBody
import java.util.UUID
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ForwardAttachmentsTest {
    @get:Rule val directory = TemporaryFolder()
    private lateinit var database: MailDatabase
    private lateinit var stores: UtMessageStoreProvider
    private lateinit var account: UtMailAccount
    private var previous: java.io.File? = null

    @Before
    fun setup() {
        previous = BinaryTempFileBody.getTempDirectory()
        BinaryTempFileBody.setTempDirectory(directory.newFolder("mime"))
        database = MailDatabase(directory.root.toPath().resolve("mail.sqlite"))
        stores = UtMessageStoreProvider(directory.root.toPath(), TestLogger())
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
        account = UtMailAccount(
            AccountIdFactory.create(),
            "Fixture",
            "fixture@example.invalid",
            server,
            server.copy(type = "smtp", port = 465),
            UUID.randomUUID().toString(),
        ).also { AccountSettingsStorage(database).insert(it) }
        stores.seedMessage(account.id, "1", raw())
    }

    @After
    fun cleanup() {
        stores.close()
        database.close()
        BinaryTempFileBody.setTempDirectory(previous)
    }

    private fun factory(withCache: Boolean) = ResponseDraftFactory(
        database,
        stores,
        if (withCache) {
            CachedAttachmentStore(stores, privateExportDirectory(directory.root.toPath().resolve("forward")))
        } else {
            null
        },
    )

    @Test
    fun `a forward carries the cached attachments of the original and sends them on`() {
        val id = factory(true).create(account.id, "INBOX", "1", ResponseMode.FORWARD)
        val store = OutgoingMailStore(database)
        val attached = store.attachments(account.id, id).single()
        assertThat(attached.name).isEqualTo("fixture.bin")
        assertThat(attached.mimeType).isEqualTo("application/octet-stream")
        assertThat(attached.size).isEqualTo(6L)
        // Nothing of the original is left in the private read directory.
        assertThat(directory.root.toPath().resolve("forward").toFile().list().orEmpty().isEmpty()).isTrue()
    }

    @Test
    fun `replies and forwards without a cache carry no attachments`() {
        val store = OutgoingMailStore(database)
        val noCache = factory(false).create(account.id, "INBOX", "1", ResponseMode.FORWARD)
        assertThat(store.attachments(account.id, noCache)).isEmpty()
        val reply = factory(true).create(account.id, "INBOX", "1", ResponseMode.REPLY)
        assertThat(store.attachments(account.id, reply)).isEmpty()
    }

    private fun raw() = "From: sender@example.invalid\r\nSubject: Fixture\r\nMessage-ID: <orig@example.invalid>\r\n" +
        "Content-Type: multipart/mixed; boundary=fixture\r\n\r\n" +
        "--fixture\r\nContent-Type: text/plain\r\n\r\nBody\r\n" +
        "--fixture\r\nContent-Type: application/octet-stream; name=fixture.bin\r\n" +
        "Content-Disposition: attachment; filename=fixture.bin\r\n" +
        "Content-Transfer-Encoding: base64\r\n\r\nAAECAwQF\r\n--fixture--\r\n"
}
