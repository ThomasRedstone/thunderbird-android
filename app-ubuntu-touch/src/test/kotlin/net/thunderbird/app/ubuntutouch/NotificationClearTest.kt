package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.util.UUID
import kotlinx.coroutines.Dispatchers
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

class NotificationClearTest {
    @get:Rule val directory = TemporaryFolder()
    private val cleared = mutableListOf<AccountId>()
    private val notifier = object : NewMailNotifier {
        override fun newMail(account: AccountId, accountName: String, count: Int) = Unit
        override fun clear(account: AccountId) {
            cleared += account
        }
    }

    @Test
    fun `opening an account opens its inbox and clears that account only`() = runTest {
        withModel { model, first, _ ->
            model.event(LiveMailEvent.OpenAccount(first))
            idle(model)
            assertThat(model.state.value.folder?.id).isEqualTo("INBOX")
            assertThat(cleared).isEqualTo(listOf(first))
            model.event(LiveMailEvent.OpenFolder(MailFolder("INBOX", "Inbox")))
            idle(model)
            assertThat(cleared).isEqualTo(listOf(first, first))
        }
    }

    @Test
    fun `opening a folder other than the inbox clears nothing`() = runTest {
        withModel { model, first, _ ->
            model.event(LiveMailEvent.OpenAccount(first))
            idle(model)
            cleared.clear()
            model.event(LiveMailEvent.OpenFolder(MailFolder("Archive", "Archive")))
            idle(model)
            assertThat(cleared).isEmpty()
        }
    }

    @Test
    fun `opening the unified inbox clears every account`() = runTest {
        withModel { model, first, second ->
            model.event(LiveMailEvent.OpenUnifiedInbox)
            idle(model)
            assertThat(cleared.toSet()).isEqualTo(setOf(first, second))
        }
    }

    private suspend fun kotlinx.coroutines.test.TestScope.withModel(
        block: suspend (LiveMailViewModel, AccountId, AccountId) -> Unit,
    ) {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
            val first = account(manager)
            val second = account(manager)
            val model = LiveMailViewModel(manager, InboxRepository, backgroundScope, notifications = notifier)
            block(model, first, second)
        }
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
        withTimeout(5000) { model.state.first { !it.busy } }
    }
}

private object InboxRepository : LiveMailRepository {
    private val inbox = MailFolder("INBOX", "Inbox")
    private val archive = MailFolder("Archive", "Archive")
    override fun folders(account: AccountId) = listOf(inbox, archive)
    override fun messages(account: AccountId, folder: String) = emptyList<MailSummary>()
    override fun content(account: AccountId, folder: String, uid: String): MailContent = error("No cached message")
    override fun refresh(account: AccountId, folder: String?) = Unit
    override fun download(account: AccountId, folder: String, uid: String) = Unit
}
