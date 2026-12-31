package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.ui.text.input.TextFieldValue
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.message.QuotedTextMode
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.thunderbird.app.ubuntutouch.AccountPasswords
import net.thunderbird.app.ubuntutouch.AccountSettingsStorage
import net.thunderbird.app.ubuntutouch.ComposeField
import net.thunderbird.app.ubuntutouch.ComposerEvent
import net.thunderbird.app.ubuntutouch.DraftExtras
import net.thunderbird.app.ubuntutouch.FakeComposerOutbox
import net.thunderbird.app.ubuntutouch.FakeCredentialStore
import net.thunderbird.app.ubuntutouch.MailDatabase
import net.thunderbird.app.ubuntutouch.OutgoingDraftExtras
import net.thunderbird.app.ubuntutouch.OutgoingMailStore
import net.thunderbird.app.ubuntutouch.OutgoingState
import net.thunderbird.app.ubuntutouch.ResponseSeed
import net.thunderbird.app.ubuntutouch.SendOutcome
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.app.ubuntutouch.UtMailAccount
import net.thunderbird.app.ubuntutouch.plainTextBody
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The composer's own flow, as in Thunderbird: Write, back, discard, send, From across accounts and the quote. */
@OptIn(ExperimentalCoroutinesApi::class)
class ComposerFlowTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `Write opens a new draft for the given account, or the first account when none is given`() = runTest {
        MailDatabase(directory.root.toPath().resolve("write.sqlite")).use { database ->
            val manager = manager(database)
            val (first, second) = manager.findAll().map { it.id }
            val store = OutgoingMailStore(database)
            val testSubject = ComposerViewModel(manager, store, FakeComposerOutbox(store), backgroundScope)

            testSubject.event(ComposerEvent.Write(second))
            val opened = testSubject.state.first { !it.busy && it.selected != null }
            assertThat(opened.account).isEqualTo(second)
            assertThat(opened.selected?.state).isEqualTo(OutgoingState.DRAFT)
            assertThat(store.list(second).map { it.id }).isEqualTo(listOf(checkNotNull(opened.selected).id))
            assertThat(opened.closed).isFalse()
            assertThat(opened.fromChoices.map { it.account }).isEqualTo(listOf(first, second))

            testSubject.event(ComposerEvent.Back)
            testSubject.state.first { !it.busy && it.closed }
            testSubject.event(ComposerEvent.Write(null))
            val default = testSubject.state.first { !it.busy && it.selected != null }
            assertThat(default.account).isEqualTo(first)
            assertThat(default.closed).isFalse()
        }
    }

    @Test
    fun `back drops a message with nothing in it, keeps any other as a draft, and closes the composer`() = runTest {
        MailDatabase(directory.root.toPath().resolve("back.sqlite")).use { database ->
            val manager = manager(database)
            val account = manager.findAll().first().id
            val store = OutgoingMailStore(database)
            val outbox = FakeComposerOutbox(store)
            val testSubject = ComposerViewModel(manager, store, outbox, backgroundScope)

            testSubject.event(ComposerEvent.Write(account))
            val empty = checkNotNull(testSubject.state.first { !it.busy && it.selected != null }.selected).id
            testSubject.event(ComposerEvent.Back)
            val closed = testSubject.state.first { !it.busy }
            assertThat(closed.closed).isTrue()
            assertThat(closed.selected).isEqualTo(null)
            assertThat(store.list(account).map { it.id }).doesNotContain(empty)
            assertThat(outbox.discardedCopies).isEqualTo(listOf(account to empty))

            testSubject.event(ComposerEvent.Write(account))
            val kept = checkNotNull(testSubject.state.first { !it.busy && it.selected != null }.selected).id
            testSubject.event(ComposerEvent.Change(ComposeField.SUBJECT, TextFieldValue("Kept")))
            testSubject.event(ComposerEvent.Back)
            assertThat(testSubject.state.first { !it.busy }.closed).isTrue()
            assertThat(store.get(account, kept).subject).isEqualTo("Kept")
            assertThat(outbox.discardedCopies).isEqualTo(listOf(account to empty))
        }
    }

    @Test
    fun `discard deletes the draft and its Drafts copy and closes the composer`() = runTest {
        MailDatabase(directory.root.toPath().resolve("discard.sqlite")).use { database ->
            val manager = manager(database)
            val account = manager.findAll().first().id
            val store = OutgoingMailStore(database)
            val outbox = FakeComposerOutbox(store)
            val testSubject = ComposerViewModel(manager, store, outbox, backgroundScope)
            testSubject.event(ComposerEvent.Write(account))
            val id = checkNotNull(testSubject.state.first { !it.busy && it.selected != null }.selected).id
            testSubject.event(ComposerEvent.Change(ComposeField.SUBJECT, TextFieldValue("Unwanted")))
            testSubject.event(ComposerEvent.Save)
            testSubject.state.first { !it.busy && !it.dirty }

            testSubject.event(ComposerEvent.Discard)
            assertThat(testSubject.state.first { !it.busy }.closed).isTrue()
            assertThat(store.list(account)).isEqualTo(emptyList())
            assertThat(outbox.discardedCopies).isEqualTo(listOf(account to id))
        }
    }

    @Test
    fun `a sent message closes the composer and one that failed stays open with its reason`() = runTest {
        MailDatabase(directory.root.toPath().resolve("send.sqlite")).use { database ->
            val manager = manager(database)
            val account = manager.findAll().first().id
            val store = OutgoingMailStore(database)
            val outbox = FakeComposerOutbox(store) { if (it == 1) SendOutcome.FAILED else SendOutcome.SENT }
            val testSubject = ComposerViewModel(manager, store, outbox, backgroundScope)

            testSubject.event(ComposerEvent.Write(account))
            testSubject.state.first { !it.busy && it.selected != null }
            testSubject.event(ComposerEvent.Change(ComposeField.TO, TextFieldValue("to@example.invalid")))
            testSubject.event(ComposerEvent.Change(ComposeField.SUBJECT, TextFieldValue("First")))
            testSubject.event(ComposerEvent.Queue)
            val failed = testSubject.state.first { !it.busy && outbox.attempts == 1 }
            assertThat(failed.closed).isFalse()
            assertThat(failed.selected?.state).isEqualTo(OutgoingState.FAILED)

            testSubject.event(ComposerEvent.Write(account))
            testSubject.state.first { !it.busy && it.selected?.state == OutgoingState.DRAFT }
            testSubject.event(ComposerEvent.Change(ComposeField.TO, TextFieldValue("to@example.invalid")))
            testSubject.event(ComposerEvent.Change(ComposeField.SUBJECT, TextFieldValue("Second")))
            testSubject.event(ComposerEvent.Queue)
            val sent = testSubject.state.first { !it.busy && outbox.attempts == 2 }
            assertThat(outbox.sent).isEqualTo(1)
            assertThat(sent.closed).isTrue()
        }
    }

    @Test
    fun `choosing another account's identity in From moves the draft to that account`() = runTest {
        MailDatabase(directory.root.toPath().resolve("from.sqlite")).use { database ->
            val manager = manager(database)
            val (first, second) = manager.findAll().map { it.id }
            val store = OutgoingMailStore(database)
            val outbox = FakeComposerOutbox(store)
            val testSubject = ComposerViewModel(manager, store, outbox, backgroundScope)
            testSubject.event(ComposerEvent.Write(first))
            val id = checkNotNull(testSubject.state.first { !it.busy && it.selected != null }.selected).id
            testSubject.event(ComposerEvent.Change(ComposeField.SUBJECT, TextFieldValue("Moved")))

            testSubject.event(ComposerEvent.FromAccount(second, 0))
            val moved = testSubject.state.first { !it.busy && it.account == second }
            assertThat(moved.selected?.id).isEqualTo(id)
            assertThat(store.get(second, id).subject).isEqualTo("Moved")
            assertThat(store.list(first)).isEqualTo(emptyList())
            assertThat(outbox.discardedCopies).isEqualTo(listOf(first to id))
            assertThat(moved.identities.single().email).isEqualTo("second@example.invalid")
        }
    }

    @Test
    fun `a removed quote is kept removed with the draft and left out of the sent message`() = runTest {
        MailDatabase(directory.root.toPath().resolve("quote-hide.sqlite")).use { database ->
            val (testSubject, outbox, draft) = reply(database)
            val store = OutgoingMailStore(database)
            assertThat(testSubject.state.value.quoteMode).isEqualTo(QuotedTextMode.SHOW)

            testSubject.event(ComposerEvent.QuotedText(QuotedTextMode.HIDE))
            assertThat(store.quotedTextMode(draft)).isEqualTo(QuotedTextMode.HIDE)
            testSubject.event(ComposerEvent.Back)
            testSubject.state.first { !it.busy && it.closed }
            testSubject.event(ComposerEvent.Open(draft))
            assertThat(testSubject.state.first { !it.busy && it.selected != null }.quoteMode)
                .isEqualTo(QuotedTextMode.HIDE)

            testSubject.event(ComposerEvent.Queue)
            testSubject.state.first { !it.busy && outbox.queued == 1 }
            val body = plainTextBody(outbox.built.single()).orEmpty()
            assertThat(body).contains("My reply")
            assertThat(body).doesNotContain("> Original")
        }
    }

    @Test
    fun `an included quote is sent again after it was removed`() = runTest {
        MailDatabase(directory.root.toPath().resolve("quote-show.sqlite")).use { database ->
            val (testSubject, outbox, draft) = reply(database)
            testSubject.event(ComposerEvent.QuotedText(QuotedTextMode.HIDE))
            testSubject.event(ComposerEvent.QuotedText(QuotedTextMode.SHOW))
            assertThat(OutgoingMailStore(database).quotedTextMode(draft)).isEqualTo(QuotedTextMode.SHOW)

            testSubject.event(ComposerEvent.Queue)
            testSubject.state.first { !it.busy && outbox.queued == 1 }
            assertThat(plainTextBody(outbox.built.single()).orEmpty()).contains("> Original")
        }
    }

    @Test
    fun `Edit quoted text drops the HTML quote so the message goes as the edited text`() = runTest {
        MailDatabase(directory.root.toPath().resolve("quote-edit.sqlite")).use { database ->
            val (testSubject, _, draft) = reply(database) { id, body ->
                OutgoingDraftExtras(database).put(id, DraftExtras(html = "<p>My reply</p>", textAtOpen = body))
            }
            val store = OutgoingMailStore(database)
            assertThat(testSubject.state.value.quoteHtml).isTrue()

            testSubject.event(ComposerEvent.EditQuote)
            assertThat(testSubject.state.value.quoteHtml).isFalse()
            assertThat(store.hasHtmlQuote(draft)).isFalse()
        }
    }

    private suspend fun kotlinx.coroutines.test.TestScope.reply(
        database: MailDatabase,
        extras: (id: String, body: String) -> Unit = { _, _ -> },
    ): Triple<ComposerViewModel, FakeComposerOutbox, String> {
        val manager = manager(database)
        val account = manager.findAll().first().id
        val store = OutgoingMailStore(database)
        val draft = store.create(
            account,
            ResponseSeed(
                to = "recipient@example.invalid",
                subject = "Re: Fixture",
                body = REPLY,
                inReplyTo = "<parent@example.invalid>",
                references = "<parent@example.invalid>",
            ),
        )
        extras(draft.id, REPLY)
        val outbox = FakeComposerOutbox(store)
        val testSubject = ComposerViewModel(manager, store, outbox, backgroundScope)
        testSubject.event(ComposerEvent.Resume(ComposeRequest(account, draft.id)))
        testSubject.state.first { !it.busy && it.selected != null }
        return Triple(testSubject, outbox, draft.id)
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
            listOf(
                "First" to "first@example.invalid",
                "Second" to "second@example.invalid",
            ).forEach { (name, address) ->
                createWithPasswords(
                    UtMailAccount(
                        AccountIdFactory.create(),
                        name,
                        address,
                        server,
                        server.copy(type = "smtp", port = 465),
                        UUID.randomUUID().toString(),
                    ),
                    AccountPasswords("fixture", "fixture"),
                )
            }
        }
    }

    private companion object {
        const val REPLY = "My reply\n\nAnn wrote:\n> Original\n"
    }
}
