package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.ui.text.input.TextFieldValue
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.Multipart
import com.fsck.k9.mail.ServerSettings
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.thunderbird.app.ubuntutouch.AccountPasswords
import net.thunderbird.app.ubuntutouch.AccountSettingsStorage
import net.thunderbird.app.ubuntutouch.ComposeField
import net.thunderbird.app.ubuntutouch.ComposerEvent
import net.thunderbird.app.ubuntutouch.FakeComposerOutbox
import net.thunderbird.app.ubuntutouch.FakeCredentialStore
import net.thunderbird.app.ubuntutouch.ImportedFile
import net.thunderbird.app.ubuntutouch.MailDatabase
import net.thunderbird.app.ubuntutouch.OutgoingMailStore
import net.thunderbird.app.ubuntutouch.OutgoingState
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.app.ubuntutouch.UtMailAccount
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ComposerAttachmentTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `attach keeps unsaved edits lists the file and remove drops it`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = manager(database)
            val store = OutgoingMailStore(database)
            val testSubject = ComposerViewModel(manager, store, FakeComposerOutbox(store), backgroundScope)
            testSubject.event(ComposerEvent.Account(manager.findAll().single().id))
            testSubject.state.first { !it.busy }
            testSubject.event(ComposerEvent.New)
            testSubject.state.first { !it.busy }
            testSubject.event(ComposerEvent.Change(ComposeField.SUBJECT, TextFieldValue("Unsaved subject")))

            testSubject.event(ComposerEvent.Attach("photo.jpg", "image/jpeg", byteArrayOf(1, 2, 3)))
            val attached = testSubject.state.first { !it.busy }
            assertThat(attached.attachments.map { it.name }).isEqualTo(listOf("photo.jpg"))
            assertThat(attached.fields.getValue(ComposeField.SUBJECT).text).isEqualTo("Unsaved subject")

            testSubject.event(ComposerEvent.RemoveAttachment(attached.attachments.single().id))
            assertThat(testSubject.state.first { !it.busy }.attachments.size).isEqualTo(0)
        }
    }

    @Test
    fun `an unusable file shows a notice and leaves the draft intact`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = manager(database)
            val store = OutgoingMailStore(database)
            val testSubject = ComposerViewModel(manager, store, FakeComposerOutbox(store), backgroundScope)
            testSubject.event(ComposerEvent.Account(manager.findAll().single().id))
            testSubject.state.first { !it.busy }
            testSubject.event(ComposerEvent.New)
            testSubject.state.first { !it.busy }
            testSubject.event(ComposerEvent.Attach("empty.bin", "application/octet-stream", ByteArray(0)))
            val after = testSubject.state.first { !it.busy }
            assertThat(after.notice).isNotNull()
            assertThat(after.selected?.state).isEqualTo(OutgoingState.DRAFT)
            assertThat(after.attachments.size).isEqualTo(0)
        }
    }

    @Test
    fun `attachments survive reopening and queueing freezes them`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = manager(database)
            val store = OutgoingMailStore(database)
            val outbox = FakeComposerOutbox(store)
            val testSubject = ComposerViewModel(manager, store, outbox, backgroundScope)
            testSubject.event(ComposerEvent.Account(manager.findAll().single().id))
            testSubject.state.first { !it.busy }
            testSubject.event(ComposerEvent.New)
            testSubject.state.first { !it.busy }
            val id = checkNotNull(testSubject.state.value.selected).id
            testSubject.event(ComposerEvent.Change(ComposeField.TO, TextFieldValue("recipient@example.invalid")))
            testSubject.event(ComposerEvent.Change(ComposeField.SUBJECT, TextFieldValue("Attached")))
            testSubject.event(ComposerEvent.Attach("a.txt", "text/plain", "x".toByteArray()))
            testSubject.state.first { !it.busy }
            testSubject.event(ComposerEvent.Back)
            testSubject.state.first { !it.busy }
            testSubject.event(ComposerEvent.Open(id))
            assertThat(testSubject.state.first { !it.busy }.attachments.size).isEqualTo(1)
            testSubject.event(ComposerEvent.Queue)
            testSubject.state.first { !it.busy && outbox.queued == 1 }
            val frozen = outbox.built.single().body as Multipart
            assertThat(frozen.count).isEqualTo(2)
        }
    }

    @Test
    fun `files shared into the app open a new draft with them attached and keep the open one`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = manager(database)
            val store = OutgoingMailStore(database)
            val testSubject = ComposerViewModel(manager, store, FakeComposerOutbox(store), backgroundScope)
            val account = manager.findAll().single().id
            testSubject.event(ComposerEvent.Account(account))
            testSubject.state.first { !it.busy }
            testSubject.event(ComposerEvent.New)
            val first = testSubject.state.first { !it.busy && it.selected != null }.selected
            testSubject.event(ComposerEvent.Change(ComposeField.SUBJECT, TextFieldValue("Kept")))

            testSubject.event(
                ComposerEvent.Share(
                    listOf(
                        ImportedFile("a.txt", "text/plain", byteArrayOf(1)),
                        ImportedFile("empty.bin", "application/octet-stream", byteArrayOf()),
                    ),
                ),
            )
            val shared = testSubject.state.first { !it.busy && it.selected?.id != first?.id }
            assertThat(shared.attachments.map { it.name }).isEqualTo(listOf("a.txt"))
            assertThat(shared.notice).isNotNull()
            assertThat(store.get(account, checkNotNull(first).id)?.subject).isEqualTo("Kept")
            assertThat(store.list(account).size).isEqualTo(2)
        }
    }

    private fun manager(database: MailDatabase): UtAccountManager {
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
        return UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore()).apply {
            createWithPasswords(
                UtMailAccount(
                    AccountIdFactory.create(),
                    "Fixture",
                    "fixture@example.invalid",
                    server,
                    server.copy(type = "smtp", port = 465),
                    UUID.randomUUID().toString(),
                ),
                AccountPasswords("fixture", "fixture"),
            )
        }
    }
}
