package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import assertk.assertThat
import assertk.assertions.isEqualTo
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import net.thunderbird.app.ubuntutouch.CachedMailHit
import net.thunderbird.app.ubuntutouch.CachedSearchScope
import net.thunderbird.app.ubuntutouch.MailContent
import net.thunderbird.app.ubuntutouch.MailFolder
import net.thunderbird.app.ubuntutouch.MailSummary
import net.thunderbird.app.ubuntutouch.ResponseMode
import net.thunderbird.app.ubuntutouch.UtMailAccount
import net.thunderbird.app.ubuntutouch.searchAccount
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Test

class LiveMailScreenTest : ComposeUiTestHarness() {
    @Test
    fun `unified search labels and selects the account when mailbox UIDs collide`() = runComposeTest {
        val first = searchAccount("Primary")
        val second = searchAccount("Secondary")
        val folder = MailFolder("INBOX", "Inbox")
        val message = MailSummary("1", "Found", "Sender", false)
        val hits = listOf(first, second).map { CachedMailHit(it.id, folder, message) }
        var event: LiveMailEvent? = null
        val state = LiveMailState(
            listOf(first, second),
            account = first.id,
            folder = folder,
            searchScope = CachedSearchScope.ALL_ACCOUNTS,
            searchHits = hits,
        )
        setContent { ThunderbirdBoltTheme { LiveMailScreen(state) { event = it } } }
        onNodeWithText("Primary\nInbox\nFound\nSender").assertIsDisplayed()
        onNodeWithText("Secondary\nInbox\nFound\nSender").performClick()
        assertThat(event).isEqualTo(LiveMailEvent.OpenSearchResult(hits.last()))
    }

    private fun searchAccount(name: String): UtMailAccount {
        val id = AccountIdFactory.create()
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
        return UtMailAccount(id, name, "fixture@example.invalid", settings, settings.copy(type = "smtp"), id.toString())
    }

    @Test
    fun `account search renders duplicate UIDs as separate folder results`() = runComposeTest {
        val account = AccountIdFactory.create()
        val message = MailSummary("1", "Found", "Sender", false)
        val first = CachedMailHit(account, MailFolder("INBOX", "Inbox"), message)
        val second = CachedMailHit(account, MailFolder("Archive", "Archive"), message)
        var event: LiveMailEvent? = null
        val state = LiveMailState(
            emptyList(),
            account = account,
            folder = first.folder,
            searchScope = CachedSearchScope.ACCOUNT,
            searchHits = listOf(first, second),
            query = "Found",
        )
        setContent { ThunderbirdBoltTheme { LiveMailScreen(state) { event = it } } }
        onNodeWithText("Inbox\nFound\nSender").assertIsDisplayed()
        onNodeWithText("Archive\nFound\nSender").performClick()
        assertThat(event).isEqualTo(LiveMailEvent.OpenSearchResult(second))
        onNodeWithTag("search-scope-folder").performClick()
        assertThat(event).isEqualTo(LiveMailEvent.SearchScope(CachedSearchScope.FOLDER))
    }

    @Test
    fun `the search app bar submits the query and the results page clears it`() = runComposeTest {
        var event: LiveMailEvent? = null
        val state = mutableStateOf(
            LiveMailState(emptyList(), account = AccountIdFactory.create(), folder = MailFolder("INBOX", "Inbox")),
        )
        setContent { ThunderbirdBoltTheme { LiveMailScreen(state.value, openNavigation = {}) { event = it } } }
        onNodeWithContentDescription("Search").performClick()
        onNodeWithTag("mail-search-field").assertIsFocused().performTextInput("Budget λ")
        onNodeWithTag("mail-search-submit").performClick()
        assertThat(event).isEqualTo(LiveMailEvent.Search("Budget λ"))
        onNodeWithTag("mail-search-field").assertDoesNotExist()
        // the view model then shows the query: the results page
        state.value = state.value.copy(query = "Budget λ")
        onNodeWithText("Search results").assertIsDisplayed()
        onNodeWithText("Offline search · Uncached text, HTML and attachments are not searched").assertIsDisplayed()
        onNodeWithContentDescription("Open navigation").assertDoesNotExist()
        onNodeWithContentDescription("Clear search").performClick()
        assertThat(event).isEqualTo(LiveMailEvent.Search(""))
    }

    @Test
    fun `search on server is offered for a typed query and reports a failure`() = runComposeTest {
        var event: LiveMailEvent? = null
        val state = LiveMailState(
            emptyList(),
            account = AccountIdFactory.create(),
            folder = MailFolder("INBOX", "Inbox"),
            query = "needle",
            serverSearch = true,
            serverSearchFailed = true,
        )
        setContent { ThunderbirdBoltTheme { LiveMailScreen(state) { event = it } } }
        onNodeWithText("Remote search failed").assertIsDisplayed()
        onNodeWithTag("mail-search-on-server").performClick()
        assertThat(event).isEqualTo(LiveMailEvent.SearchOnServer)
    }

    @Test
    fun `cancel requests teardown but keeps navigation disabled until the worker settles`() = runComposeTest {
        val state = mutableStateOf(
            LiveMailState(
                emptyList(),
                account = AccountIdFactory.create(),
                folder = MailFolder("INBOX", "Inbox"),
                content = MailContent(MailSummary("1", "Fixture", "Sender", true), "Body", true),
                busy = true,
                canCancel = true,
            ),
        )
        var event: LiveMailEvent? = null
        setContent {
            ThunderbirdBoltTheme {
                LiveMailScreen(state.value) {
                    event = it
                    state.value = state.value.copy(cancelling = true)
                }
            }
        }
        onNodeWithText("Cancel operation").performClick()
        assertThat(event).isEqualTo(LiveMailEvent.Cancel)
        onNodeWithText("Cancel operation").assertIsNotEnabled()
        onNodeWithContentDescription("Navigate up").assertIsNotEnabled()
        onNodeWithText("Cancelling…").assertIsDisplayed()
    }

    @Test
    fun `partial reader offers explicit full download and displays cached plain text`() = runComposeTest {
        val summary = MailSummary("1", "Fixture subject", "Fixture sender", true)
        var event: LiveMailEvent? = null
        val state = LiveMailState(
            emptyList(),
            account = AccountIdFactory.create(),
            folder = MailFolder("INBOX", "Inbox"),
            content = MailContent(summary, "Cached plain text", false),
        )
        setContent { ThunderbirdBoltTheme { LiveMailScreen(state) { event = it } } }
        onNodeWithText("Cached plain text").assertIsDisplayed()
        onNodeWithText("Only a preview is cached.").assertIsDisplayed()
        onNodeWithText("Download complete message").performClick()
        assertThat(event).isEqualTo(LiveMailEvent.Download)
    }

    @Test
    fun `busy mailbox disables search, sort, sync and navigation`() = runComposeTest {
        val list = LiveMailState(
            emptyList(),
            account = AccountIdFactory.create(),
            folder = MailFolder("INBOX", "Inbox"),
            busy = true,
        )
        val state = mutableStateOf(list)
        setContent { ThunderbirdBoltTheme { LiveMailScreen(state.value, openNavigation = {}) {} } }
        onNodeWithText("Working…").assertIsDisplayed()
        onNodeWithContentDescription("Open navigation").assertIsNotEnabled()
        onNodeWithContentDescription("Search").assertIsNotEnabled()
        onNodeWithContentDescription("Sort by…").assertIsNotEnabled()
        state.value = list.copy(content = MailContent(MailSummary("1", "Fixture", "Sender", true), "Body", true))
        onNodeWithContentDescription("Navigate up").assertIsNotEnabled()
        onNodeWithContentDescription("More options").performClick()
        onNodeWithText("Sync").assertIsNotEnabled()
    }

    @Test
    fun `reader offers read and star toggles and disables them while working`() = runComposeTest {
        val state = mutableStateOf(
            LiveMailState(
                emptyList(),
                account = AccountIdFactory.create(),
                folder = MailFolder("INBOX", "Inbox"),
                content = MailContent(MailSummary("1", "Fixture", "Sender", true), "Body", true),
            ),
        )
        var event: LiveMailEvent? = null
        setContent { ThunderbirdBoltTheme { LiveMailScreen(state.value) { event = it } } }
        onNodeWithContentDescription("Mark read").performClick()
        assertThat(event).isEqualTo(LiveMailEvent.ChangeFlag(Flag.SEEN, true))
        onNodeWithContentDescription("Add star").performClick()
        assertThat(event).isEqualTo(LiveMailEvent.ChangeFlag(Flag.FLAGGED, true))
        onNodeWithContentDescription("Message actions").performClick()
        onNodeWithText("Star message").assertDoesNotExist()
        state.value = state.value.copy(busy = true)
        onNodeWithContentDescription("Mark read").assertIsNotEnabled()
        onNodeWithContentDescription("Add star").assertIsNotEnabled()
    }

    @Test
    fun `marking a read message unread returns to the list as Thunderbird does`() = runComposeTest {
        var event: LiveMailEvent? = null
        val content = MailContent(MailSummary("1", "Fixture", "Sender", false), "Body", true)
        setContent {
            ThunderbirdBoltTheme {
                LiveMailScreen(
                    LiveMailState(
                        emptyList(),
                        account = AccountIdFactory.create(),
                        folder = MailFolder("INBOX", "Inbox"),
                        content = content,
                    ),
                ) { event = it }
            }
        }
        onNodeWithContentDescription("Mark unread").performClick()
        assertThat(event).isEqualTo(LiveMailEvent.ChangeFlag(Flag.SEEN, false, returnToList = true))
    }

    @Test
    fun `reply actions dispatch distinct modes and require complete plain text`() = runComposeTest {
        val state = mutableStateOf(
            LiveMailState(
                emptyList(),
                account = AccountIdFactory.create(),
                folder = MailFolder("INBOX", "Inbox"),
                content = MailContent(MailSummary("1", "Fixture", "Sender", false), "Body", true),
            ),
        )
        var event: LiveMailEvent? = null
        setContent { ThunderbirdBoltTheme { LiveMailScreen(state.value) { event = it } } }
        onNodeWithContentDescription("Reply").performClick()
        waitForIdle()
        assertThat(event).isEqualTo(LiveMailEvent.Respond(ResponseMode.REPLY))
        event = null
        onNodeWithContentDescription("Message actions").performClick()
        onNodeWithText("Reply all").performClick()
        waitForIdle()
        assertThat(event).isEqualTo(LiveMailEvent.Respond(ResponseMode.REPLY_ALL))
        onNodeWithContentDescription("Message actions").performClick()
        onNodeWithText("Forward").performClick()
        waitForIdle()
        assertThat(event).isEqualTo(LiveMailEvent.Respond(ResponseMode.FORWARD))
        state.value = state.value.copy(content = checkNotNull(state.value.content).copy(complete = false))
        onNodeWithContentDescription("Message actions").assertDoesNotExist()
        onNodeWithContentDescription("Reply").assertDoesNotExist()
        state.value =
            state.value.copy(content = checkNotNull(state.value.content).copy(complete = true, plainText = false))
        onNodeWithText("Forward").assertDoesNotExist()
    }

    @Test
    fun `reader navigation stays in the current folder list`() = runComposeTest {
        val first = MailSummary("1", "First", "Sender", false)
        val middle = MailSummary("2", "Middle", "Sender", false)
        val last = MailSummary("3", "Last", "Sender", false)
        val state = mutableStateOf(
            LiveMailState(
                emptyList(),
                account = AccountIdFactory.create(),
                folder = MailFolder("INBOX", "Inbox"),
                messages = listOf(first, middle, last),
                content = MailContent(middle, "Body", true),
            ),
        )
        var event: LiveMailEvent? = null
        setContent { ThunderbirdBoltTheme { LiveMailScreen(state.value) { event = it } } }

        onNodeWithContentDescription("More options").performClick()
        onNodeWithText("Previous message").performClick()
        waitForIdle()
        assertThat(event).isEqualTo(LiveMailEvent.OpenMessage(first.id))
        onNodeWithContentDescription("More options").performClick()
        onNodeWithText("Next message").performClick()
        waitForIdle()
        assertThat(event).isEqualTo(LiveMailEvent.OpenMessage(last.id))

        state.value = state.value.copy(searchScope = CachedSearchScope.ACCOUNT)
        onNodeWithContentDescription("More options").performClick()
        onNodeWithText("Previous message").assertDoesNotExist()
        onNodeWithText("Next message").assertDoesNotExist()
    }
}
