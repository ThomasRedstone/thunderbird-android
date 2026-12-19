package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.thunderbird.app.ubuntutouch.AccountPasswords
import net.thunderbird.app.ubuntutouch.AccountSettingsStorage
import net.thunderbird.app.ubuntutouch.CachedMailHit
import net.thunderbird.app.ubuntutouch.CachedSearchScope
import net.thunderbird.app.ubuntutouch.FakeCredentialStore
import net.thunderbird.app.ubuntutouch.LiveMailRepository
import net.thunderbird.app.ubuntutouch.MailContent
import net.thunderbird.app.ubuntutouch.MailDatabase
import net.thunderbird.app.ubuntutouch.MailFolder
import net.thunderbird.app.ubuntutouch.MailSummary
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.app.ubuntutouch.UtMailAccount
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SearchWideViewModelTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `typing in the unified inbox searches every account and every folder`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val accounts = manager(database)
            val (first, second) = accounts.findAll().map { it.id }
            val repository = TwoFolderRepository(first, second)
            val testSubject = LiveMailViewModel(accounts, repository, backgroundScope)
            testSubject.event(LiveMailEvent.OpenUnifiedInbox)
            testSubject.state.first { !it.busy }

            testSubject.event(LiveMailEvent.Search("needle"))
            val found = testSubject.state.first { !it.busy && it.query == "needle" }

            assertThat(found.searchScope).isEqualTo(CachedSearchScope.UNIFIED_INBOX)
            assertThat(found.searchesEverywhere).isTrue()
            assertThat(found.searchHits.map { it.account to it.folder.id })
                .containsExactlyInAnyOrder(first to "Archive", second to "Archive", second to "INBOX")
        }
    }

    @Test
    fun `the unified inbox keeps to its own messages when that is chosen`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val accounts = manager(database)
            val (first, second) = accounts.findAll().map { it.id }
            val testSubject = LiveMailViewModel(accounts, TwoFolderRepository(first, second), backgroundScope)
            testSubject.event(LiveMailEvent.OpenUnifiedInbox)
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.Search("needle"))
            testSubject.state.first { !it.busy && it.query == "needle" }

            testSubject.event(LiveMailEvent.SearchScope(CachedSearchScope.UNIFIED_INBOX))
            val inboxes = testSubject.state.first { !it.busy && it.unifiedInboxOnly }

            assertThat(inboxes.searchesEverywhere).isFalse()
            assertThat(inboxes.searchHits.map { it.account to it.folder.id }).isEqualTo(listOf(second to "INBOX"))

            testSubject.event(LiveMailEvent.SearchScope(CachedSearchScope.ALL_ACCOUNTS))
            val everywhere = testSubject.state.first { !it.busy && !it.unifiedInboxOnly }
            assertThat(everywhere.searchHits.size).isEqualTo(3)
        }
    }

    @Test
    fun `opening a result of the unified search opens its real folder and back returns to the search`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val accounts = manager(database)
            val (first, second) = accounts.findAll().map { it.id }
            val repository = TwoFolderRepository(first, second)
            val testSubject = LiveMailViewModel(accounts, repository, backgroundScope)
            testSubject.event(LiveMailEvent.OpenUnifiedInbox)
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.Search("needle"))
            val found = testSubject.state.first { !it.busy && it.query == "needle" }

            testSubject.event(LiveMailEvent.OpenSearchResult(found.searchHits.single { it.account == first }))
            val reading = testSubject.state.first { !it.busy && it.content != null }

            assertThat(reading.account).isEqualTo(first)
            assertThat(reading.folder?.id).isEqualTo("Archive")
            assertThat(reading.content?.body).isEqualTo("body of $first/Archive/1")

            testSubject.event(LiveMailEvent.Back)
            val back = testSubject.state.first { !it.busy && it.content == null }
            assertThat(back.searchScope).isEqualTo(CachedSearchScope.UNIFIED_INBOX)
            assertThat(back.query).isEqualTo("needle")
            assertThat(back.searchHits.size).isEqualTo(3)
        }
    }

    @Test
    fun `account and folder scopes of an open account do not reach other accounts`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val accounts = manager(database)
            val (first, second) = accounts.findAll().map { it.id }
            val testSubject = LiveMailViewModel(accounts, TwoFolderRepository(first, second), backgroundScope)
            testSubject.event(LiveMailEvent.OpenAccount(first))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenFolder(MailFolder("INBOX", "Inbox")))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.Search("needle"))
            val folder = testSubject.state.first { !it.busy && it.query == "needle" }
            assertThat(folder.messages).isEqualTo(emptyList())

            testSubject.event(LiveMailEvent.SearchScope(CachedSearchScope.ACCOUNT))
            val account = testSubject.state.first { !it.busy && it.searchScope == CachedSearchScope.ACCOUNT }
            assertThat(account.searchHits.map { it.account to it.folder.id }).isEqualTo(listOf(first to "Archive"))

            testSubject.event(LiveMailEvent.SearchScope(CachedSearchScope.ALL_ACCOUNTS))
            val everywhere = testSubject.state.first { !it.busy && it.searchScope == CachedSearchScope.ALL_ACCOUNTS }
            assertThat(everywhere.searchHits.size).isEqualTo(3)
        }
    }

    private fun manager(database: MailDatabase): UtAccountManager {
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
            repeat(2) { index ->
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

class SearchWideScreenTest : ComposeUiTestHarness() {
    @Test
    fun `the unified inbox offers its own messages and search everywhere`() = runComposeTest {
        val account = AccountIdFactory.create()
        val folder = MailFolder("unified_inbox", "Unified Inbox")
        var event: LiveMailEvent? = null
        val state = LiveMailState(
            emptyList(),
            account = account,
            folder = folder,
            searchScope = CachedSearchScope.UNIFIED_INBOX,
            query = "needle",
            searchHits = listOf(
                CachedMailHit(account, MailFolder("Archive", "Archive"), MailSummary("1", "S", "F", false)),
            ),
        )
        setContent { ThunderbirdBoltTheme { LiveMailScreen(state) { event = it } } }

        onNodeWithTag("search-scope-everywhere").assertIsDisplayed()
        onNodeWithTag("search-scope-unified").performClick()
        assertThat(event).isEqualTo(LiveMailEvent.SearchScope(CachedSearchScope.UNIFIED_INBOX))
        onNodeWithTag("search-scope-everywhere").performClick()
        assertThat(event).isEqualTo(LiveMailEvent.SearchScope(CachedSearchScope.ALL_ACCOUNTS))
    }
}

/** Two accounts with an Inbox and an Archive; "needle" is in both Archives and in the second account's Inbox. */
private class TwoFolderRepository(private val first: AccountId, private val second: AccountId) : LiveMailRepository {
    private val inbox = MailFolder("INBOX", "Inbox")
    private val archive = MailFolder("Archive", "Archive")
    private val rows = mapOf(
        Triple(first, "INBOX", "1") to "no match",
        Triple(first, "Archive", "1") to "needle",
        Triple(second, "INBOX", "1") to "needle",
        Triple(second, "Archive", "1") to "needle",
    )

    override fun folders(account: AccountId) = listOf(inbox, archive)
    override fun folderWithRole(account: AccountId, role: net.thunderbird.feature.mail.folder.FolderRole) =
        inbox.takeIf { role == net.thunderbird.feature.mail.folder.FolderRole.INBOX }

    override fun messages(account: AccountId, folder: String) = rows.entries
        .filter { it.key.first == account && it.key.second == folder }
        .map { MailSummary(it.key.third, it.value, "sender", true, effectiveDate = 10) }

    override fun content(account: AccountId, folder: String, uid: String) =
        MailContent(messages(account, folder).single { it.id == uid }, "body of $account/$folder/$uid", true)

    override fun refresh(account: AccountId, folder: String?) = Unit
    override fun download(account: AccountId, folder: String, uid: String) = Unit
    override fun pendingFlags(account: AccountId) = 0
}
