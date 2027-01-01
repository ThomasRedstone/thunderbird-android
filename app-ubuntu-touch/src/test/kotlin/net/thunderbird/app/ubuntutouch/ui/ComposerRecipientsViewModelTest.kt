package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.ui.text.input.TextFieldValue
import assertk.assertThat
import assertk.assertions.containsExactly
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
import net.thunderbird.app.ubuntutouch.FakeComposerOutbox
import net.thunderbird.app.ubuntutouch.FakeCredentialStore
import net.thunderbird.app.ubuntutouch.MailDatabase
import net.thunderbird.app.ubuntutouch.OutgoingMailStore
import net.thunderbird.app.ubuntutouch.ResponseSeed
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.app.ubuntutouch.UtMailAccount
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.message.composer.ui.pendingValue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ComposerRecipientsViewModelTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `from row offers the account identity`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val subject = composer(database, this)

            val state = subject.state.value

            assertThat(state.identities.map { it.label }).containsExactly("Fixture <fixture@example.invalid>")
            assertThat(state.identity).isEqualTo(0)
        }
    }

    @Test
    fun `cc and bcc rows stay hidden on a new message until expanded`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val subject = composer(database, this)

            assertThat(subject.state.value.ccBcc.any).isFalse()
            subject.event(ComposerEvent.ExpandCcBcc)

            assertThat(subject.state.value.ccBcc.cc).isTrue()
            assertThat(subject.state.value.ccBcc.bcc).isTrue()
        }
    }

    @Test
    fun `a draft with cc opens with the cc row shown and bcc hidden`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val subject = composer(database, this, cc = "copy@example.invalid")

            assertThat(subject.state.value.ccBcc.cc).isTrue()
            assertThat(subject.state.value.ccBcc.bcc).isFalse()
        }
    }

    @Test
    fun `a reply draft starts with its quote shown and the toggle hides it without losing it`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val body = "\n\nOn Mon, Jane wrote:\n> Hello\n"
            val subject = composer(database, this, body = body)
            assertThat(subject.state.value.quoteMode).isEqualTo(QuotedTextMode.SHOW)

            subject.event(ComposerEvent.QuotedText(QuotedTextMode.HIDE))

            assertThat(subject.state.value.quoteMode).isEqualTo(QuotedTextMode.HIDE)
            assertThat(subject.state.value.fields.getValue(ComposeField.BODY)).isEqualTo(TextFieldValue(body))
        }
    }

    @Test
    fun `typing a cc reveals the row and a plain draft has no quote toggle`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val subject = composer(database, this)

            subject.event(ComposerEvent.Change(ComposeField.CC, TextFieldValue("copy@example.invalid")))

            assertThat(subject.state.value.ccBcc.cc).isTrue()
            assertThat(subject.state.value.quoteMode).isEqualTo(QuotedTextMode.NONE)
        }
    }

    @Test
    fun `a reply opens with its recipients as chips, as RecipientSelectView tokenizes them`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val subject = composer(database, this, to = "Bob Smith <bob@example.invalid>", cc = "copy@example.invalid")
            val fields = subject.state.value.fields

            assertThat(fields.getValue(ComposeField.TO).text).isEqualTo("Bob Smith <bob@example.invalid>, ")
            assertThat(fields.getValue(ComposeField.CC).text).isEqualTo("copy@example.invalid, ")
            assertThat(fields.getValue(ComposeField.BCC).text).isEqualTo("")
            assertThat(pendingValue(fields.getValue(ComposeField.TO)).text).isEqualTo("")
        }
    }

    private suspend fun composer(
        database: MailDatabase,
        scope: kotlinx.coroutines.test.TestScope,
        to: String = "",
        cc: String = "",
        body: String = "",
    ): ComposerViewModel {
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
        val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore()).apply {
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
        val store = OutgoingMailStore(database)
        val account = manager.findAll().single().id
        val subject = ComposerViewModel(manager, store, FakeComposerOutbox(store), scope.backgroundScope)
        subject.event(ComposerEvent.Account(account))
        subject.state.first { !it.busy }
        val draft = store.create(account, ResponseSeed(to = to, cc = cc, body = body))
        subject.event(ComposerEvent.Open(draft.id))
        subject.state.first { !it.busy && it.selected != null }
        return subject
    }
}
