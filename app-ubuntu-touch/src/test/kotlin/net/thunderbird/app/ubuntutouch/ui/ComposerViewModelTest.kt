package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.ui.text.input.TextFieldValue
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import com.fsck.k9.backend.api.FolderInfo
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mail.ServerSettings
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import net.thunderbird.app.ubuntutouch.AccountPasswords
import net.thunderbird.app.ubuntutouch.AccountSettingsStorage
import net.thunderbird.app.ubuntutouch.ComposeField
import net.thunderbird.app.ubuntutouch.ComposerEvent
import net.thunderbird.app.ubuntutouch.FakeComposerOutbox
import net.thunderbird.app.ubuntutouch.FakeCredentialStore
import net.thunderbird.app.ubuntutouch.MailDatabase
import net.thunderbird.app.ubuntutouch.MaliitTextEdit
import net.thunderbird.app.ubuntutouch.OutgoingMailStore
import net.thunderbird.app.ubuntutouch.OutgoingState
import net.thunderbird.app.ubuntutouch.ResponseSeed
import net.thunderbird.app.ubuntutouch.SendOutcome
import net.thunderbird.app.ubuntutouch.SentCopyStore
import net.thunderbird.app.ubuntutouch.StoreTestFixtures
import net.thunderbird.app.ubuntutouch.StoredIdentity
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.app.ubuntutouch.UtIdentityStore
import net.thunderbird.app.ubuntutouch.UtMailAccount
import net.thunderbird.app.ubuntutouch.plainTextBody
import net.thunderbird.core.android.account.Identity
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ComposerViewModelTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `picked identity persists with the draft and the queued message is from it with its signature`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = manager(database)
            val account = manager.findAll().single()
            val store = OutgoingMailStore(database)
            val identities = UtIdentityStore(database)
            val default = identities.list(account).single()
            val work = StoredIdentity(
                "work",
                Identity("Work", "Work Name", "work@example.invalid", "Work sig", true, false, "reply@example.invalid"),
            )
            identities.save(account, listOf(default, work))
            val outbox = FakeComposerOutbox(store)
            val testSubject = ComposerViewModel(manager, store, outbox, backgroundScope, identityStore = identities)
            testSubject.event(ComposerEvent.Account(account.id))
            testSubject.state.first { !it.busy }
            testSubject.event(ComposerEvent.New)
            val created = testSubject.state.first { !it.busy }
            val id = checkNotNull(created.selected).id
            assertThat(created.fields.getValue(ComposeField.BODY).text).isEqualTo("")
            assertThat(created.identities.map { it.email })
                .isEqualTo(listOf("fixture@example.invalid", "work@example.invalid"))
            assertThat(created.identity).isEqualTo(0)

            testSubject.event(ComposerEvent.Identity(1))
            assertThat(testSubject.state.value.signature).isEqualTo("-- \nWork sig")
            testSubject.event(ComposerEvent.Change(ComposeField.TO, TextFieldValue("to@example.invalid")))
            testSubject.event(ComposerEvent.Change(ComposeField.SUBJECT, TextFieldValue("Identity")))
            testSubject.event(ComposerEvent.Keyboard(ComposeField.BODY, MaliitTextEdit.Commit("Hello")))
            testSubject.event(ComposerEvent.Back)
            testSubject.state.first { !it.busy }
            testSubject.event(ComposerEvent.Open(id))
            val reopened = testSubject.state.first { !it.busy }
            assertThat(reopened.identity).isEqualTo(1)
            assertThat(reopened.fields.getValue(ComposeField.BODY).text).isEqualTo("Hello")

            testSubject.event(ComposerEvent.Queue)
            testSubject.state.first { !it.busy }
            val sent = outbox.built.single()
            assertThat(sent.from.single().toString()).isEqualTo("Work Name <work@example.invalid>")
            assertThat(sent.replyTo.single().address).isEqualTo("reply@example.invalid")
            assertThat(plainTextBody(sent).orEmpty().lines().joinToString("\n") { it.trimEnd() })
                .isEqualTo("Hello\n\n--\nWork sig")
        }
    }

    @Test
    fun `autosave and back preserve latest edits and queue sends at once, a failure stays in the Outbox for retry`() =
        runTest {
            MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
                val manager = manager(database)
                val store = OutgoingMailStore(database)
                val outbox = FakeComposerOutbox(store) { if (it == 1) SendOutcome.FAILED else SendOutcome.SENT }
                val testSubject = ComposerViewModel(manager, store, outbox, backgroundScope)
                testSubject.event(ComposerEvent.Account(manager.findAll().single().id))
                testSubject.state.first { !it.busy }
                testSubject.event(ComposerEvent.New)
                testSubject.state.first { !it.busy }
                val id = checkNotNull(testSubject.state.value.selected).id
                testSubject.event(ComposerEvent.Change(ComposeField.TO, TextFieldValue("recipient@example.invalid")))
                testSubject.event(ComposerEvent.Change(ComposeField.SUBJECT, TextFieldValue("Old")))
                testSubject.event(ComposerEvent.Change(ComposeField.SUBJECT, TextFieldValue("Latest")))
                testSubject.event(ComposerEvent.Keyboard(ComposeField.BODY, MaliitTextEdit.Commit("Hello λ\nBody")))
                advanceTimeBy(401)
                testSubject.state.first { !it.dirty }
                assertThat(store.get(manager.findAll().single().id, id).subject).isEqualTo("Latest")
                testSubject.event(ComposerEvent.Change(ComposeField.SUBJECT, TextFieldValue("Before back")))
                testSubject.event(ComposerEvent.Back)
                testSubject.state.first { !it.busy }
                assertThat(testSubject.state.value.selected).isEqualTo(null)
                testSubject.event(ComposerEvent.Open(id))
                testSubject.state.first { !it.busy }
                assertThat(testSubject.state.value.fields.getValue(ComposeField.SUBJECT).text)
                    .isEqualTo("Before back")
                assertThat(outbox.attempts).isEqualTo(0)
                // Thunderbird's Send: queueing sends at once; this attempt fails and the message stays queued.
                testSubject.event(ComposerEvent.Queue)
                testSubject.state.first { !it.busy }
                assertThat(testSubject.state.value.selected?.state).isEqualTo(OutgoingState.FAILED)
                assertThat(outbox.attempts).isEqualTo(1)
                testSubject.event(ComposerEvent.Retry)
                testSubject.state.first { !it.busy }
                assertThat(testSubject.state.value.selected).isEqualTo(null)
                assertThat(outbox.sent).isEqualTo(1)
            }
        }

    @Test
    fun `uncertain delivery needs explicit confirmation and cancel performs no attempt`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = manager(database)
            val store = OutgoingMailStore(database)
            val account = manager.findAll().single()
            val draft = store.create(account.id)
            store.save(account.id, draft.id, "recipient@example.invalid", "Fixture", "Body")
            val outbox = FakeComposerOutbox(store) { if (it == 1) SendOutcome.UNCERTAIN else SendOutcome.SENT }
            val testSubject = ComposerViewModel(manager, store, outbox, backgroundScope)
            testSubject.event(ComposerEvent.Account(account.id))
            testSubject.state.first { !it.busy }
            testSubject.event(ComposerEvent.Open(draft.id))
            testSubject.state.first { !it.busy }
            testSubject.event(ComposerEvent.Queue)
            testSubject.state.first { !it.busy }
            assertThat(testSubject.state.value.selected?.state).isEqualTo(OutgoingState.UNCERTAIN)
            testSubject.event(ComposerEvent.Retry)
            assertThat(testSubject.state.value.confirmRetry).isTrue()
            assertThat(outbox.attempts).isEqualTo(1)
            testSubject.event(ComposerEvent.CancelRetry)
            testSubject.event(ComposerEvent.ConfirmRetry)
            assertThat(outbox.attempts).isEqualTo(1)
            testSubject.event(ComposerEvent.Retry)
            testSubject.event(ComposerEvent.ConfirmRetry)
            testSubject.state.first { !it.busy }
            assertThat(testSubject.state.value.selected).isEqualTo(null)
            assertThat(outbox.attempts).isEqualTo(2)
            assertThat(outbox.sent).isEqualTo(1)
        }
    }

    @Test
    fun `failed draft save keeps input and does not leak raw errors`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = manager(database)
            val store = OutgoingMailStore(database)
            val testSubject = ComposerViewModel(manager, store, FakeComposerOutbox(store), backgroundScope)
            testSubject.event(ComposerEvent.Account(manager.findAll().single().id))
            testSubject.state.first { !it.busy }
            testSubject.event(ComposerEvent.New)
            testSubject.state.first { !it.busy }
            testSubject.event(ComposerEvent.Change(ComposeField.SUBJECT, TextFieldValue("Keep\r\nInjected")))
            testSubject.event(ComposerEvent.Save)
            testSubject.state.first { !it.busy }
            assertThat(testSubject.state.value.dirty).isTrue()
            assertThat(testSubject.state.value.fields.getValue(ComposeField.SUBJECT).text).isEqualTo("Keep\r\nInjected")
            assertThat(testSubject.state.value.notice.orEmpty().contains("Keep")).isFalse()
            testSubject.event(ComposerEvent.Back)
            testSubject.state.first { !it.busy }
            assertThat(testSubject.state.value.selected != null).isTrue()
        }
    }

    @Test
    fun `close flush persists edits before debounce and failed flush preserves editor`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = manager(database)
            val store = OutgoingMailStore(database)
            val testSubject = ComposerViewModel(manager, store, FakeComposerOutbox(store), backgroundScope)
            val account = manager.findAll().single().id
            testSubject.event(ComposerEvent.Account(account))
            testSubject.state.first { !it.busy }
            testSubject.event(ComposerEvent.New)
            testSubject.state.first { !it.busy }
            val id = checkNotNull(testSubject.state.value.selected).id
            testSubject.event(ComposerEvent.Change(ComposeField.SUBJECT, TextFieldValue("Immediate close")))
            testSubject.event(ComposerEvent.Change(ComposeField.CC, TextFieldValue("copy@example.invalid")))
            testSubject.event(ComposerEvent.Keyboard(ComposeField.BCC, MaliitTextEdit.Commit("blind@example.invalid")))
            assertThat(testSubject.flushForClose()).isTrue()
            assertThat(store.get(account, id).subject).isEqualTo("Immediate close")
            assertThat(store.get(account, id).cc).isEqualTo("copy@example.invalid")
            assertThat(store.get(account, id).bcc).isEqualTo("blind@example.invalid")
            testSubject.event(ComposerEvent.Change(ComposeField.SUBJECT, TextFieldValue("Invalid\r\nheader")))
            assertThat(testSubject.flushForClose()).isFalse()
            assertThat(testSubject.state.value.dirty).isTrue()
            assertThat(
                testSubject.state.value.fields.getValue(ComposeField.SUBJECT).text,
            ).isEqualTo("Invalid\r\nheader")
            assertThat(store.get(account, id).subject).isEqualTo("Immediate close")
            testSubject.event(ComposerEvent.Change(ComposeField.SUBJECT, TextFieldValue("Recovered")))
            assertThat(testSubject.flushForClose()).isTrue()
            assertThat(store.get(account, id).subject).isEqualTo("Recovered")
        }
    }

    @Test
    fun `background flush saves immediately without waiting for debounce`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = manager(database)
            val store = OutgoingMailStore(database)
            val testSubject = ComposerViewModel(manager, store, FakeComposerOutbox(store), backgroundScope)
            val account = manager.findAll().single().id
            testSubject.event(ComposerEvent.Account(account))
            testSubject.state.first { !it.busy }
            testSubject.event(ComposerEvent.New)
            testSubject.state.first { !it.busy }
            val id = checkNotNull(testSubject.state.value.selected).id
            testSubject.event(ComposerEvent.Change(ComposeField.BODY, TextFieldValue("Background edit")))
            testSubject.flushOnBackground()
            testSubject.state.first { !it.busy }
            assertThat(store.get(account, id).body).isEqualTo("Background edit")
            assertThat(testSubject.state.value.dirty).isFalse()
        }
    }

    @Test
    fun `resumed response keeps threading during edits and cannot replace dirty input`() = runTest {
        MailDatabase(directory.root.toPath().resolve("response.sqlite")).use { database ->
            val manager = manager(database)
            val account = manager.findAll().single().id
            val store = OutgoingMailStore(database)
            val draft = store.create(
                account,
                ResponseSeed(
                    to = "recipient@example.invalid",
                    subject = "Re: Fixture",
                    body = "> Original",
                    inReplyTo = "<parent@example.invalid>",
                    references = "<parent@example.invalid>",
                ),
            )
            val testSubject = ComposerViewModel(manager, store, FakeComposerOutbox(store), backgroundScope)
            testSubject.event(ComposerEvent.Resume(ComposeRequest(account, draft.id, "Saved response")))
            testSubject.state.first { !it.busy }
            assertThat(testSubject.state.value.selected?.id).isEqualTo(draft.id)
            assertThat(testSubject.state.value.notice).isEqualTo("Saved response")
            testSubject.event(ComposerEvent.Change(ComposeField.BODY, TextFieldValue("Reply\n> Original")))
            testSubject.event(ComposerEvent.Resume(ComposeRequest(account, "must-not-open")))
            assertThat(testSubject.flushForClose()).isTrue()
            assertThat(store.get(account, draft.id).body).isEqualTo("Reply\n> Original")
            assertThat(store.get(account, draft.id).inReplyTo).isEqualTo("<parent@example.invalid>")
        }
    }

    @Test
    fun `the Sent folder choice is stored locally and close waits for it`() = runTest {
        MailDatabase(directory.root.toPath().resolve("sent.sqlite")).use { database ->
            val manager = manager(database)
            val account = manager.findAll().single().id
            val seeds = StoreTestFixtures(database, directory.root)
            seeds.createFolders(account, FolderInfo("Sent", "Sent", FolderType.SENT))
            val store = OutgoingMailStore(database)
            val draft = store.create(account)
            store.save(account, draft.id, "recipient@example.invalid", "Fixture", "Body")
            val testSubject = ComposerViewModel(
                manager,
                store,
                FakeComposerOutbox(store),
                backgroundScope,
                SentCopyStore(database, seeds.stores),
            )
            testSubject.event(ComposerEvent.Resume(ComposeRequest(account, draft.id)))
            testSubject.state.first { !it.busy }
            assertThat(testSubject.state.value.sentTarget).isEqualTo("Sent")
            testSubject.event(ComposerEvent.SentFolder(null))
            assertThat(testSubject.flushForClose()).isTrue()
            assertThat(testSubject.state.value.sentTarget).isEqualTo(null)
        }
    }

    @Test
    fun `the Sent folder settings show the folders the store has now, not when the composer opened`() = runTest {
        MailDatabase(directory.root.toPath().resolve("sent-late.sqlite")).use { database ->
            val manager = manager(database)
            val account = manager.findAll().single().id
            val seeds = StoreTestFixtures(database, directory.root)
            val store = OutgoingMailStore(database)
            val draft = store.create(account)
            val testSubject = ComposerViewModel(
                manager,
                store,
                FakeComposerOutbox(store),
                backgroundScope,
                SentCopyStore(database, seeds.stores),
            )
            testSubject.event(ComposerEvent.Resume(ComposeRequest(account, draft.id)))
            testSubject.state.first { !it.busy }
            assertThat(testSubject.state.value.sentTarget).isEqualTo(null)

            // The folder list arrives from the server while the composer is open.
            seeds.createFolders(account, FolderInfo("Sent", "Sent", FolderType.SENT))
            testSubject.event(ComposerEvent.SentSettings)

            val shown = testSubject.state.first { it.sentTarget != null }
            assertThat(shown.sentTarget).isEqualTo("Sent")
            assertThat(shown.sentFolders.map { it.id }).containsExactly("Sent")
        }
    }

    @Test
    fun `an empty subject is warned about once and the next queue goes through`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = manager(database)
            val store = OutgoingMailStore(database)
            val outbox = FakeComposerOutbox(store)
            val testSubject = ComposerViewModel(manager, store, outbox, backgroundScope)
            testSubject.event(ComposerEvent.Account(manager.findAll().single().id))
            testSubject.state.first { !it.busy }
            testSubject.event(ComposerEvent.New)
            testSubject.state.first { !it.busy }
            testSubject.event(ComposerEvent.Change(ComposeField.TO, TextFieldValue("to@example.invalid")))

            testSubject.event(ComposerEvent.Queue)
            assertThat(testSubject.state.value.emptySubjectNotified).isTrue()
            assertThat(outbox.queued).isEqualTo(0)

            testSubject.event(ComposerEvent.Queue)
            testSubject.state.first { !it.busy && outbox.queued == 1 }
            assertThat(outbox.queued).isEqualTo(1)
        }
    }

    @Test
    fun `a message with a subject is queued without a warning`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = manager(database)
            val store = OutgoingMailStore(database)
            val outbox = FakeComposerOutbox(store)
            val testSubject = ComposerViewModel(manager, store, outbox, backgroundScope)
            testSubject.event(ComposerEvent.Account(manager.findAll().single().id))
            testSubject.state.first { !it.busy }
            testSubject.event(ComposerEvent.New)
            testSubject.state.first { !it.busy }
            testSubject.event(ComposerEvent.Change(ComposeField.TO, TextFieldValue("to@example.invalid")))
            testSubject.event(ComposerEvent.Change(ComposeField.SUBJECT, TextFieldValue("Hi")))
            testSubject.event(ComposerEvent.Queue)
            testSubject.state.first { !it.busy && outbox.queued == 1 }
            assertThat(testSubject.state.value.emptySubjectNotified).isFalse()
            assertThat(outbox.queued).isEqualTo(1)
            // Thunderbird's Send: queueing in the Outbox sends it at once, no second tap.
            assertThat(outbox.sent).isEqualTo(1)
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
