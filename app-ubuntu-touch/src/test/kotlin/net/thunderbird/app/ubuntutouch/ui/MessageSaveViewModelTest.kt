package net.thunderbird.app.ubuntutouch.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.nio.file.Path
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.thunderbird.app.ubuntutouch.AccountPasswords
import net.thunderbird.app.ubuntutouch.AccountSettingsStorage
import net.thunderbird.app.ubuntutouch.CachedAttachmentStore
import net.thunderbird.app.ubuntutouch.CachedMessageExport
import net.thunderbird.app.ubuntutouch.ContentExportBroker
import net.thunderbird.app.ubuntutouch.ContentExportController
import net.thunderbird.app.ubuntutouch.ContentExportJournal
import net.thunderbird.app.ubuntutouch.ExportBrokerState
import net.thunderbird.app.ubuntutouch.ExportDestination
import net.thunderbird.app.ubuntutouch.ExportLeasePhase
import net.thunderbird.app.ubuntutouch.ExportTransferReference
import net.thunderbird.app.ubuntutouch.FakeCredentialStore
import net.thunderbird.app.ubuntutouch.MailDatabase
import net.thunderbird.app.ubuntutouch.MailMessageKey
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.app.ubuntutouch.UtMailAccount
import net.thunderbird.app.ubuntutouch.UtMessageStoreProvider
import net.thunderbird.app.ubuntutouch.seedMessage
import net.thunderbird.app.ubuntutouch.withBinaryTempDirectory
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.folder.LegacyFolderIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MessageSaveViewModelTest {
    @get:Rule val directory = TemporaryFolder()

    private var previousMime: java.io.File? = null

    @org.junit.Before
    fun captureMimeDirectory() {
        previousMime = com.fsck.k9.mail.internet.BinaryTempFileBody.getTempDirectory()
    }

    @org.junit.After
    fun restoreMimeDirectory() {
        com.fsck.k9.mail.internet.BinaryTempFileBody.setTempDirectory(previousMime)
    }

    @Test
    fun `attachment selection is local and changed cached bytes cannot export a stale reference`() = runTest {
        com.fsck.k9.mail.internet.BinaryTempFileBody.setTempDirectory(directory.newFolder("mime"))
        fixture { stores, accounts, controller, broker ->
            val account = accounts.findAll().single().id
            val raw = "Content-Type: multipart/mixed; boundary=x\r\n\r\n" +
                "--x\r\nContent-Type: text/plain\r\n\r\nBody\r\n" +
                "--x\r\nContent-Type: application/octet-stream\r\n" +
                "Content-Disposition: attachment; filename=file.bin\r\n" +
                "Content-Transfer-Encoding: base64\r\n\r\nAAECAw==\r\n--x--\r\n"
            stores.seedMessage(account, "1", raw)
            val testSubject = MessageSaveViewModel(controller, accounts, backgroundScope)
            testSubject.state.first { !it.busy }
            testSubject.event(MessageSaveEvent.Attachments(MailMessageKey(account, "INBOX", "1")))
            val listed = testSubject.state.first { !it.busy }
            val reference = listed.attachments.single().reference
            assertThat(listed.pending).isEqualTo(null)
            assertThat(broker.charges).isEqualTo(0)
            stores.seedMessage(account, "1", raw.replace("AAECAw==", "BAUGBw=="))
            testSubject.event(MessageSaveEvent.Prepare(account, "INBOX", "1", reference))
            val rejected = testSubject.state.first { !it.busy }
            assertThat(rejected.pending?.record).isEqualTo(null)
            assertThat(rejected.notice != null).isTrue()
            assertThat(broker.charges).isEqualTo(0)
        }
    }

    @Test
    fun `reader attachment position resolves current protected part and rejects mismatched metadata`() = runTest {
        com.fsck.k9.mail.internet.BinaryTempFileBody.setTempDirectory(directory.newFolder("mime"))
        fixture { stores, accounts, controller, broker ->
            val account = accounts.findAll().single().id
            val raw = "Content-Type: multipart/mixed; boundary=x\r\n\r\n" +
                "--x\r\nContent-Type: text/plain\r\n\r\nBody\r\n" +
                "--x\r\nContent-Type: application/octet-stream\r\n" +
                "Content-Disposition: attachment; filename=file.bin\r\n" +
                "Content-Transfer-Encoding: base64\r\n\r\nAAECAw==\r\n--x--\r\n"
            stores.seedMessage(account, "1", raw)
            val testSubject = MessageSaveViewModel(controller, accounts, backgroundScope)
            testSubject.state.first { !it.busy }
            val key = MailMessageKey(account, "INBOX", "1")
            testSubject.event(MessageSaveEvent.PrepareAttachment(key, 0, "other.bin", "application/octet-stream"))
            val rejected = testSubject.state.first { !it.busy }
            assertThat(rejected.pending?.record).isEqualTo(null)
            assertThat(broker.charges).isEqualTo(0)
            testSubject.event(MessageSaveEvent.PrepareAttachment(key, 0, "file.bin", "application/octet-stream"))
            val ready = testSubject.state.first { !it.busy }
            assertThat(ready.pending?.record?.phase).isEqualTo(ExportLeasePhase.READY)
            assertThat(ready.destinations).isEqualTo(listOf(broker.destination))
            assertThat(broker.charges).isEqualTo(0)
        }
    }

    @Test
    fun `open lists only peers for the attachment type and creates the transfer with that type`() = runTest {
        com.fsck.k9.mail.internet.BinaryTempFileBody.setTempDirectory(directory.newFolder("mime"))
        fixture { stores, accounts, controller, broker ->
            val account = accounts.findAll().single().id
            val raw = "Content-Type: multipart/mixed; boundary=x\r\n\r\n" +
                "--x\r\nContent-Type: text/plain\r\n\r\nBody\r\n" +
                "--x\r\nContent-Type: image/png\r\n" +
                "Content-Disposition: attachment; filename=pic.png\r\n" +
                "Content-Transfer-Encoding: base64\r\n\r\nAAECAw==\r\n--x--\r\n"
            stores.seedMessage(account, "1", raw)
            val testSubject = MessageSaveViewModel(controller, accounts, backgroundScope)
            testSubject.state.first { !it.busy }
            val key = MailMessageKey(account, "INBOX", "1")
            testSubject.event(MessageSaveEvent.Attachments(key, open = true))
            assertThat(testSubject.state.first { !it.busy }.opening).isTrue()
            testSubject.event(MessageSaveEvent.PrepareAttachment(key, 0, "pic.png", "image/png", open = true))
            val ready = testSubject.state.first { !it.busy }
            assertThat(ready.contentType).isEqualTo("pictures")
            assertThat(broker.destinationTypes).isEqualTo(listOf("pictures"))
            testSubject.event(MessageSaveEvent.Select(broker.destination))
            testSubject.state.first { !it.busy }
            assertThat(broker.createTypes).isEqualTo(listOf("pictures"))
            assertThat(broker.charges).isEqualTo(1)
        }
    }

    @Test
    fun `save keeps listing every peer`() = runTest {
        fixture { _, accounts, controller, broker ->
            val testSubject = MessageSaveViewModel(controller, accounts, backgroundScope)
            testSubject.state.first { !it.busy }
            testSubject.event(MessageSaveEvent.Prepare(accounts.findAll().single().id, "INBOX", "1"))
            testSubject.state.first { !it.busy }
            assertThat(broker.destinationTypes).isEqualTo(listOf("all"))
        }
    }

    @Test
    fun `receiver discovery failure keeps prepared export visible and refresh can retry selection`() = runTest {
        fixture { stores, accounts, controller, broker ->
            val testSubject = MessageSaveViewModel(controller, accounts, backgroundScope)
            testSubject.state.first { !it.busy }
            broker.discoveryFails = true
            testSubject.event(MessageSaveEvent.Prepare(accounts.findAll().single().id, "INBOX", "1"))
            val failed = testSubject.state.first { !it.busy }
            assertThat(failed.pending?.record?.phase).isEqualTo(ExportLeasePhase.READY)
            assertThat(failed.notice.orEmpty().contains("sensitive")).isEqualTo(false)
            assertThat(broker.charges).isEqualTo(0)
            broker.discoveryFails = false
            testSubject.event(MessageSaveEvent.Refresh)
            val ready = testSubject.state.first { !it.busy }
            assertThat(ready.destinations).isEqualTo(listOf(broker.destination))
            testSubject.event(MessageSaveEvent.Select(broker.destination))
            val sent = testSubject.state.first { !it.busy }
            assertThat(sent.pending?.state).isEqualTo(ExportBrokerState.CHARGED)
            assertThat(broker.charges).isEqualTo(1)
            assertThat(
                stores.get(
                    accounts.findAll().single().id,
                ).isMessagePresent(LegacyFolderIdFactory.of(accounts.findAll().single().id.value, 1L), "1"),
            ).isTrue()
        }
    }

    @Test
    fun `account mutation after prepare prevents transfer and leaves cached message`() = runTest {
        fixture { _, accounts, controller, broker ->
            val testSubject = MessageSaveViewModel(controller, accounts, backgroundScope)
            testSubject.state.first { !it.busy }
            val account = accounts.findAll().single()
            testSubject.event(MessageSaveEvent.Prepare(account.id, "INBOX", "1"))
            testSubject.state.first { !it.busy }
            accounts.updateSync(account.id) { it.copy(displayName = "Changed") }
            testSubject.event(MessageSaveEvent.Select(broker.destination))
            assertThat(testSubject.state.first { !it.busy }.pending?.record).isEqualTo(null)
            assertThat(broker.charges).isEqualTo(0)
            assertThat(
                runCatching {
                    accounts.withCurrentAccount(account) { error("must not run") }
                }.isFailure,
            ).isTrue()
        }
    }

    private suspend fun fixture(
        work: suspend (UtMessageStoreProvider, UtAccountManager, ContentExportController, SaveBroker) -> Unit,
    ) {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            UtMessageStoreProvider(directory.root.toPath(), TestLogger()).use { stores ->
                val accounts = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
                val account = UtMailAccount(
                    AccountIdFactory.create(),
                    "Fixture",
                    "fixture@example.invalid",
                    server("imap", 993),
                    server("smtp", 465),
                    "fixture-key",
                )
                accounts.createWithPasswords(account, AccountPasswords("fixture", "fixture"))
                val mime = directory.newFolder()
                withBinaryTempDirectory(mime) { stores.seedMessage(account.id, "1", "Subject: Fixture\r\n\r\nFixture") }
                val exports = directory.root.toPath().resolve("exports")
                val broker = SaveBroker()
                val controller = ContentExportController(
                    CachedMessageExport(stores, exports),
                    ContentExportJournal(directory.root.toPath().resolve("journal"), exports),
                    broker,
                    { accounts.findById(it) != null },
                    CachedAttachmentStore(stores, exports),
                )
                work(stores, accounts, controller, broker)
            }
        }
    }

    private fun server(kind: String, port: Int) = ServerSettings(
        kind,
        "localhost",
        port,
        ConnectionSecurity.SSL_TLS_REQUIRED,
        AuthType.PLAIN,
        "fixture",
        null,
        null,
    )
}

private class SaveBroker : ContentExportBroker {
    val destination = ExportDestination("fixture", "Fixture")
    var discoveryFails = false
    var charges = 0
    var current = ExportBrokerState.IN_PROGRESS
    val destinationTypes = mutableListOf<String>()
    val createTypes = mutableListOf<String>()
    override fun destinations(type: String): List<ExportDestination> {
        destinationTypes += type
        return destinations()
    }
    override fun create(destination: ExportDestination, type: String): ExportTransferReference {
        createTypes += type
        return create(destination)
    }
    override fun destinations(): List<ExportDestination> {
        check(!discoveryFails) { "sensitive-receiver-details" }
        return listOf(destination)
    }
    override fun create(
        destination: ExportDestination,
    ) = ExportTransferReference(":1.42", "/transfers/fixture/export/1")
    override fun start(reference: ExportTransferReference) = Unit
    override fun charge(
        reference: ExportTransferReference,
        file: Path,
    ) {
        charges++
        current = ExportBrokerState.CHARGED
    }
    override fun state(reference: ExportTransferReference) = current
    override fun abort(reference: ExportTransferReference) {
        current = ExportBrokerState.ABORTED
    }
}
