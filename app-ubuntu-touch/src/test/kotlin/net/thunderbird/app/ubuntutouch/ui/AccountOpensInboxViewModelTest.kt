package net.thunderbird.app.ubuntutouch.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.thunderbird.app.ubuntutouch.AccountPasswords
import net.thunderbird.app.ubuntutouch.AccountSettingsStorage
import net.thunderbird.app.ubuntutouch.CachedSearchScope
import net.thunderbird.app.ubuntutouch.FakeCredentialStore
import net.thunderbird.app.ubuntutouch.LiveMailRepository
import net.thunderbird.app.ubuntutouch.MailContent
import net.thunderbird.app.ubuntutouch.MailDatabase
import net.thunderbird.app.ubuntutouch.MailFolder
import net.thunderbird.app.ubuntutouch.MailOperation
import net.thunderbird.app.ubuntutouch.MailSummary
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.app.ubuntutouch.UtMailAccount
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Opening an account shows its Inbox, as Thunderbird opens an account's default folder: there is no folder page, and
 * back from a list goes where Thunderbird's `MessageHomeActivity` goes.
 */
class AccountOpensInboxViewModelTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `opening an account with cached folders shows its Inbox, not the first folder listed`() = runTest {
        withModel(1) { model, repository, (account) ->
            repository.folders[account] = listOf(ARCHIVE, INBOX)

            model.event(LiveMailEvent.OpenAccount(account))
            val opened = model.state.first { !it.busy }

            assertThat(opened.folder).isEqualTo(INBOX)
            assertThat(opened.messages.map { it.subject }).isEqualTo(listOf("In INBOX"))
            assertThat(repository.refreshed).isEqualTo(emptyList())
        }
    }

    @Test
    fun `opening an account whose folders were never fetched syncs them and then shows its Inbox`() = runTest {
        withModel(1) { model, repository, (account) ->
            repository.onStartupRefresh = { repository.folders[account] = listOf(ARCHIVE, INBOX) }

            model.event(LiveMailEvent.OpenAccount(account))
            val opened = model.state.first { !it.busy }

            assertThat(repository.startupRefreshes).isEqualTo(listOf(account))
            assertThat(opened.folder).isEqualTo(INBOX)
            assertThat(opened.messages.map { it.subject }).isEqualTo(listOf("In INBOX"))
        }
    }

    @Test
    fun `opening an account whose Inbox was never checked syncs that Inbox`() = runTest {
        withModel(1) { model, repository, (account) ->
            repository.folders[account] = listOf(INBOX, ARCHIVE)
            repository.neverChecked += INBOX.id

            model.event(LiveMailEvent.OpenAccount(account))
            model.state.first { !it.busy }

            assertThat(repository.refreshed).isEqualTo(listOf(account to INBOX.id))
        }
    }

    @Test
    fun `picking another account in the drawer opens that account's Inbox`() = runTest {
        withModel(2) { model, repository, (first, second) ->
            repository.folders[first] = listOf(INBOX)
            repository.folders[second] = listOf(ARCHIVE, INBOX)
            model.event(LiveMailEvent.OpenAccount(first))
            model.state.first { !it.busy }

            model.event(LiveMailEvent.OpenAccount(second))
            val opened = model.state.first { !it.busy && it.account == second }

            assertThat(opened.folder).isEqualTo(INBOX)
        }
    }

    @Test
    fun `back from another folder opens the Inbox, and back on the Inbox stays there`() = runTest {
        withModel(1) { model, repository, (account) ->
            repository.folders[account] = listOf(INBOX, ARCHIVE)
            model.event(LiveMailEvent.OpenAccount(account))
            model.state.first { !it.busy }
            model.event(LiveMailEvent.OpenFolder(ARCHIVE))
            model.state.first { !it.busy && it.folder == ARCHIVE }

            model.event(LiveMailEvent.Back)
            val inbox = model.state.first { !it.busy && it.folder == INBOX }
            assertThat(inbox.account).isEqualTo(account)
            assertThat(inbox.messages.map { it.subject }).isEqualTo(listOf("In INBOX"))

            model.event(LiveMailEvent.Back)
            assertThat(model.state.value).isEqualTo(inbox)
        }
    }

    @Test
    fun `back from a message returns to its folder's list`() = runTest {
        withModel(1) { model, repository, (account) ->
            repository.folders[account] = listOf(INBOX, ARCHIVE)
            model.event(LiveMailEvent.OpenAccount(account))
            model.state.first { !it.busy }
            model.event(LiveMailEvent.OpenFolder(ARCHIVE))
            model.state.first { !it.busy && it.folder == ARCHIVE }
            model.event(LiveMailEvent.OpenMessage("1"))
            model.state.first { !it.busy && it.content != null }

            model.event(LiveMailEvent.Back)
            val list = model.state.first { !it.busy }

            assertThat(list.content).isNull()
            assertThat(list.folder).isEqualTo(ARCHIVE)
        }
    }

    @Test
    fun `back from a folder with two accounts opens the unified inbox`() = runTest {
        withModel(2) { model, repository, (first, second) ->
            repository.folders[first] = listOf(INBOX, ARCHIVE)
            repository.folders[second] = listOf(INBOX)
            model.event(LiveMailEvent.OpenAccount(first))
            model.state.first { !it.busy }
            model.event(LiveMailEvent.OpenFolder(ARCHIVE))
            model.state.first { !it.busy && it.folder == ARCHIVE }

            model.event(LiveMailEvent.Back)
            val unified = model.state.first { !it.busy && it.searchScope == CachedSearchScope.UNIFIED_INBOX }

            assertThat(unified.content).isNull()
        }
    }

    private suspend fun kotlinx.coroutines.test.TestScope.withModel(
        count: Int,
        block: suspend (LiveMailViewModel, InboxFakeRepository, List<AccountId>) -> Unit,
    ) {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
            val repository = InboxFakeRepository(manager)
            repeat(count) { repository.create() }
            val model = LiveMailViewModel(manager, repository, backgroundScope)
            block(model, repository, manager.findAll().map { it.id })
        }
    }

    private companion object {
        val INBOX = MailFolder("INBOX", "Inbox")
        val ARCHIVE = MailFolder("Archive", "Archive")
    }
}

/** Folders per account, set by each test; every folder holds one message whose subject names the folder. */
private class InboxFakeRepository(private val manager: UtAccountManager) : LiveMailRepository {
    val folders = mutableMapOf<AccountId, List<MailFolder>>()
    val neverChecked = mutableSetOf<String>()
    val refreshed = mutableListOf<Pair<AccountId, String?>>()
    val startupRefreshes = mutableListOf<AccountId>()
    var onStartupRefresh: () -> Unit = {}

    fun create(): AccountId {
        val settings = ServerSettings(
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
            settings,
            settings.copy(type = "smtp", port = 465),
            UUID.randomUUID().toString(),
        )
        manager.createWithPasswords(account, AccountPasswords("fixture", "fixture"))
        return account.id
    }

    override fun neverChecked(account: AccountId, folder: String) = folder in neverChecked
    override fun folders(account: AccountId) = folders[account].orEmpty()
    override fun messages(account: AccountId, folder: String) = listOf(MailSummary("1", "In $folder", "Sender", true))
    override fun content(account: AccountId, folder: String, uid: String) =
        MailContent(messages(account, folder).single(), "Body of $folder", true)

    override fun refresh(account: AccountId, folder: String?) {
        refreshed += account to folder
        folder?.let { neverChecked -= it }
    }

    override fun refreshStartup(account: AccountId, operation: MailOperation) {
        startupRefreshes += account
        onStartupRefresh()
    }

    override fun download(account: AccountId, folder: String, uid: String) = Unit
}
