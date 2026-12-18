package net.thunderbird.app.ubuntutouch.ui

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.containsExactly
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
import net.thunderbird.app.ubuntutouch.MailMessageKey
import net.thunderbird.app.ubuntutouch.MailSelectionAction
import net.thunderbird.app.ubuntutouch.MailSummary
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.app.ubuntutouch.UtMailAccount
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UnifiedInboxViewModelTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `unified inbox merges every account's inbox by date and keeps each message's account`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val accounts = manager(database, 2)
            val (first, second) = accounts.findAll().map { it.id }
            val repository = UnifiedFakeRepository(
                first to listOf(MailSummary("a1", "Old from first", "x", true, effectiveDate = 100)),
                second to listOf(
                    MailSummary("b1", "New from second", "y", true, effectiveDate = 300),
                    MailSummary("b2", "Middle from second", "y", false, effectiveDate = 200),
                ),
            )
            val testSubject = LiveMailViewModel(accounts, repository, backgroundScope)

            testSubject.event(LiveMailEvent.OpenUnifiedInbox)
            val opened = testSubject.state.first { !it.busy }

            assertThat(opened.searchScope).isEqualTo(CachedSearchScope.UNIFIED_INBOX)
            assertThat(opened.searchHits.map { it.account to it.message.id })
                .containsExactly(second to "b1", second to "b2", first to "a1")
        }
    }

    @Test
    fun `unified inbox needs two accounts`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val accounts = manager(database, 1)
            val testSubject = LiveMailViewModel(accounts, UnifiedFakeRepository(), backgroundScope)

            assertFailure { testSubject.event(LiveMailEvent.OpenUnifiedInbox) }
        }
    }

    @Test
    fun `flags on selected rows go to the account that owns each message`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val accounts = manager(database, 2)
            val (first, second) = accounts.findAll().map { it.id }
            val repository = UnifiedFakeRepository(
                first to listOf(MailSummary("a1", "A", "x", true, effectiveDate = 100)),
                second to listOf(MailSummary("b1", "B", "y", true, effectiveDate = 200)),
            )
            val testSubject = LiveMailViewModel(accounts, repository, backgroundScope)
            testSubject.event(LiveMailEvent.OpenUnifiedInbox)
            testSubject.state.first { !it.busy }

            testSubject.event(LiveMailEvent.Selection(MailSelectionAction.Start))
            testSubject.event(LiveMailEvent.Selection(MailSelectionAction.All))
            testSubject.event(LiveMailEvent.Selection(MailSelectionAction.ApplyFlag(Flag.FLAGGED, true)))
            testSubject.state.first { !it.busy && it.selection.keys.isEmpty() }

            assertThat(repository.flagged.toSet()).isEqualTo(
                setOf(MailMessageKey(first, "INBOX", "a1"), MailMessageKey(second, "INBOX", "b1")),
            )
        }
    }

    @Test
    fun `opening a row reads it from its own account and back returns to the unified list`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val accounts = manager(database, 2)
            val (first, second) = accounts.findAll().map { it.id }
            val repository = UnifiedFakeRepository(
                first to listOf(MailSummary("a1", "A", "x", true, effectiveDate = 100)),
                second to listOf(MailSummary("b1", "B", "y", true, effectiveDate = 200)),
            )
            val testSubject = LiveMailViewModel(accounts, repository, backgroundScope)
            testSubject.event(LiveMailEvent.OpenUnifiedInbox)
            val list = testSubject.state.first { !it.busy }

            testSubject.event(LiveMailEvent.OpenSearchResult(list.searchHits.single { it.account == first }))
            val reading = testSubject.state.first { !it.busy && it.content != null }
            assertThat(reading.account).isEqualTo(first)
            assertThat(reading.content?.body).isEqualTo("body of $first/a1")

            testSubject.event(LiveMailEvent.ChangeFlag(Flag.FLAGGED, true))
            testSubject.state.first { !it.busy }
            assertThat(repository.flagged).containsExactly(MailMessageKey(first, "INBOX", "a1"))

            testSubject.event(LiveMailEvent.Back)
            val back = testSubject.state.first { !it.busy && it.content == null }
            assertThat(back.searchScope).isEqualTo(CachedSearchScope.UNIFIED_INBOX)
            assertThat(back.searchHits.size).isEqualTo(2)
        }
    }

    @Test
    fun `refreshing syncs the inbox of every account even when one fails`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val accounts = manager(database, 2)
            val (first, second) = accounts.findAll().map { it.id }
            val repository = UnifiedFakeRepository(first to emptyList(), second to emptyList())
            repository.failing = first
            val testSubject = LiveMailViewModel(accounts, repository, backgroundScope)
            testSubject.event(LiveMailEvent.OpenUnifiedInbox)
            testSubject.state.first { !it.busy }

            testSubject.event(LiveMailEvent.Refresh)
            val refreshed = testSubject.state.first { !it.busy && it.notice != null }

            assertThat(repository.refreshed).containsExactly(first to "INBOX", second to "INBOX")
            assertThat(refreshed.searchScope).isEqualTo(CachedSearchScope.UNIFIED_INBOX)
        }
    }

    @Test
    fun `back from the unified list returns to the account list`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val accounts = manager(database, 2)
            val testSubject = LiveMailViewModel(accounts, UnifiedFakeRepository(), backgroundScope)
            testSubject.event(LiveMailEvent.OpenUnifiedInbox)
            testSubject.state.first { !it.busy }

            testSubject.event(LiveMailEvent.Back)

            assertThat(testSubject.state.value.account).isNull()
        }
    }

    private fun manager(database: MailDatabase, count: Int): UtAccountManager {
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
        return UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore()).apply {
            repeat(count) { index ->
                createWithPasswords(
                    UtMailAccount(
                        AccountIdFactory.create(),
                        "Fixture $index",
                        "fixture$index@example.invalid",
                        settings,
                        settings.copy(type = "smtp", port = 465),
                        UUID.randomUUID().toString(),
                    ),
                    AccountPasswords("fixture", "fixture"),
                )
            }
        }
    }
}

private class UnifiedFakeRepository(vararg inboxes: Pair<AccountId, List<MailSummary>>) : LiveMailRepository {
    private val inbox = MailFolder("INBOX", "Inbox")
    private val byAccount = inboxes.toMap()
    val flagged = mutableListOf<MailMessageKey>()
    val refreshed = mutableListOf<Pair<AccountId, String?>>()
    var failing: AccountId? = null

    override fun folders(account: AccountId) = listOf(inbox)
    override fun messages(account: AccountId, folder: String) = byAccount[account].orEmpty()
    override fun content(account: AccountId, folder: String, uid: String) =
        MailContent(messages(account, folder).single { it.id == uid }, "body of $account/$uid", true)

    override fun refresh(account: AccountId, folder: String?) {
        refreshed += account to folder
        if (account == failing) error("sensitive-server-response")
    }

    override fun download(account: AccountId, folder: String, uid: String) = Unit
    override fun pendingFlags(account: AccountId) = 0
    override fun changeFlag(account: AccountId, folder: String, uid: String, flag: Flag, value: Boolean) {
        flagged += MailMessageKey(account, folder, uid)
    }

    override fun changeFlags(keys: List<MailMessageKey>, flag: Flag, value: Boolean) {
        flagged += keys
    }
}
