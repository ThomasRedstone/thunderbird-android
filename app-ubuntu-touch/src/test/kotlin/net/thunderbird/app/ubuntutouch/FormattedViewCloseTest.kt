package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import net.thunderbird.app.ubuntutouch.ui.LiveMailEvent
import net.thunderbird.app.ubuntutouch.ui.LiveMailViewModel
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The formatted view's web engine ends when the reader leaves the message it shows, and not before. */
class FormattedViewCloseTest {
    @get:Rule val directory = TemporaryFolder()

    private class RecordingViewer : MessageHtmlViewer {
        val calls = CopyOnWriteArrayList<String>()
        override val available = true
        override fun open(document: MessageHtmlDocument) {
            calls += "open ${document.subject}"
        }
        override fun close() {
            calls += "close"
        }
    }

    private val viewer = RecordingViewer()

    @Test
    fun `back to the list ends the formatted view, and another message does too`() = runTest {
        withModel { model, repository ->
            model.event(LiveMailEvent.OpenMessage("first"))
            idle(model)
            model.event(LiveMailEvent.ShowFormatted())
            awaitCalls(1)
            // Staying on the message: a reload of the same message leaves the view open.
            model.event(LiveMailEvent.OpenMessage("first"))
            idle(model)
            model.event(LiveMailEvent.Back)
            awaitCalls(2)
            assertThat(viewer.calls).containsExactly("open First", "close")

            model.event(LiveMailEvent.OpenMessage("second"))
            idle(model)
            model.event(LiveMailEvent.ShowFormatted())
            awaitCalls(3)
            model.event(LiveMailEvent.OpenMessage("first"))
            idle(model)
            awaitCalls(4)
            assertThat(viewer.calls).containsExactly("open First", "close", "open Second", "close")
            assertThat(repository.inbox.id).isEqualTo("INBOX")
        }
    }

    @Test
    fun `leaving a message whose formatted view was never opened leaves the viewer alone`() = runTest {
        withModel { model, _ ->
            model.event(LiveMailEvent.OpenMessage("first"))
            idle(model)
            model.event(LiveMailEvent.Back)
            idle(model)
            model.event(LiveMailEvent.OpenMessage("second"))
            idle(model)
            model.close()
            assertThat(viewer.calls).containsExactly()
        }
    }

    @Test
    fun `closing the mailbox ends a formatted view still open`() = runTest {
        withModel { model, _ ->
            model.event(LiveMailEvent.OpenMessage("first"))
            idle(model)
            model.event(LiveMailEvent.ShowFormatted())
            awaitCalls(1)
            model.close()
            assertThat(viewer.calls).containsExactly("open First", "close")
        }
    }

    private suspend fun withModel(block: suspend (LiveMailViewModel, HtmlRepository) -> Unit) {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
            val account = account(manager)
            val repository = HtmlRepository()
            // A scope of its own, which close() cancels, as the app's is.
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val model = LiveMailViewModel(manager, repository, scope, htmlViewer = viewer)
            model.event(LiveMailEvent.OpenAccount(account))
            idle(model)
            model.event(LiveMailEvent.OpenFolder(repository.inbox))
            idle(model)
            try {
                block(model, repository)
            } finally {
                scope.cancel()
            }
        }
    }

    private suspend fun awaitCalls(count: Int) = withContext(Dispatchers.Default) {
        withTimeout(TIMEOUT_MS) { while (viewer.calls.size < count) kotlinx.coroutines.delay(POLL_MS) }
    }

    private fun account(manager: UtAccountManager): AccountId {
        val id = AccountIdFactory.create()
        val server = ServerSettings(
            "imap",
            "mail.example.invalid",
            993,
            ConnectionSecurity.SSL_TLS_REQUIRED,
            AuthType.PLAIN,
            "fixture@example.invalid",
            null,
            null,
        )
        manager.createWithPasswords(
            UtMailAccount(
                id,
                "Controlled",
                "fixture@example.invalid",
                server,
                server.copy(type = "smtp", port = 465),
                UUID.randomUUID().toString(),
            ),
            AccountPasswords("incoming", "outgoing"),
        )
        return id
    }

    private suspend fun idle(model: LiveMailViewModel) = withContext(Dispatchers.Default) {
        withTimeout(TIMEOUT_MS) { model.state.first { !it.busy } }
    }

    private companion object {
        const val TIMEOUT_MS = 5000L
        const val POLL_MS = 10L
    }
}

/** Two cached HTML messages; no network. */
private class HtmlRepository : LiveMailRepository {
    val inbox = MailFolder("INBOX", "Inbox")
    override fun folders(account: AccountId) = listOf(inbox)
    override fun messages(account: AccountId, folder: String) = listOf(
        MailSummary("second", "Second", "Alice", false, false, 200),
        MailSummary("first", "First", "Bob", false, false, 100),
    )
    override fun content(account: AccountId, folder: String, uid: String) = MailContent(
        messages(account, folder).single { it.id == uid },
        "Body",
        complete = true,
        html = "<p>Body of $uid</p>",
    )
    override fun refresh(account: AccountId, folder: String?) = error("No network here")
    override fun download(account: AccountId, folder: String, uid: String) = error("No downloads here")
}
