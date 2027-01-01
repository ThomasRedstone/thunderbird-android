package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import kotlinx.collections.immutable.persistentListOf
import net.thunderbird.app.ubuntutouch.FolderActionRequest
import net.thunderbird.app.ubuntutouch.MailContent
import net.thunderbird.app.ubuntutouch.MailFolder
import net.thunderbird.app.ubuntutouch.MailSelectionAction
import net.thunderbird.app.ubuntutouch.MailSummary
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Test

/** The folder list's chrome as Thunderbird's list has it: search, sort and overflow in the bar, compose floating. */
class MailTopBarActionsTest : ComposeUiTestHarness() {
    private val list = LiveMailState(
        emptyList(),
        account = AccountIdFactory.create(),
        folder = MailFolder("INBOX", "Inbox"),
        messages = listOf(MailSummary("1", "Fixture", "Sender", true)),
    )
    private val labels = FolderActionLabels("Mark All Read", "Empty Trash", "Empty Spam")

    @Test
    fun `the list's top bar opens the drawer and syncs from its overflow`() = runComposeTest {
        val events = mutableListOf<LiveMailEvent>()
        var drawer = 0
        setContent {
            ThunderbirdBoltTheme { LiveMailScreen(list, openNavigation = { drawer++ }, onEvent = events::add) }
        }
        onNodeWithContentDescription("Sync").assertDoesNotExist()
        onNodeWithContentDescription("Search").assertIsEnabled()
        onNodeWithContentDescription("Sort by…").assertIsEnabled()
        onNodeWithContentDescription("Open navigation").performClick()
        onNodeWithContentDescription("Navigate up").assertDoesNotExist()
        onNodeWithContentDescription("More options").performClick()
        onNodeWithText(SYNC_FOLDER).performClick()
        assertThat(events).isEqualTo(listOf<LiveMailEvent>(LiveMailEvent.Refresh))
        assertThat(drawer).isEqualTo(1)
    }

    @Test
    fun `a message's top bar goes back up to its list and keeps sync`() = runComposeTest {
        val events = mutableListOf<LiveMailEvent>()
        val reader = list.copy(content = MailContent(list.messages.single(), "Body", true))
        setContent { ThunderbirdBoltTheme { LiveMailScreen(reader, openNavigation = {}, onEvent = events::add) } }
        onNodeWithContentDescription("Navigate up").assertIsEnabled().performClick()
        onNodeWithContentDescription("More options").performClick()
        onNodeWithText("Sync").performClick()
        onNodeWithContentDescription("Search").assertDoesNotExist()
        assertThat(events).isEqualTo(listOf(LiveMailEvent.Back, LiveMailEvent.Refresh))
    }

    @Test
    fun `the overflow menu offers select all, mark all read and the mailbox's own entries`() = runComposeTest {
        val events = mutableListOf<LiveMailEvent>()
        var opened = 0
        setContent {
            ThunderbirdBoltTheme {
                LiveMailScreen(
                    list,
                    menu = persistentListOf(MailMenuEntry("Move / copy history") { opened++ }),
                    onEvent = events::add,
                )
            }
        }
        onNodeWithContentDescription("More options").performClick()
        onNodeWithText("Move / copy history").performClick()
        onNodeWithContentDescription("More options").performClick()
        onNodeWithText(SELECT_ALL).performClick()
        onNodeWithContentDescription("More options").performClick()
        // without a confirm setting mark all read runs at once, as in Thunderbird
        onNodeWithText("Mark All Read").performClick()
        assertThat(opened).isEqualTo(1)
        assertThat(events).isEqualTo(
            listOf(
                LiveMailEvent.Selection(MailSelectionAction.Start),
                LiveMailEvent.Selection(MailSelectionAction.All),
                LiveMailEvent.MarkAllRead,
            ),
        )
    }

    @Test
    fun `emptying the trash from the overflow asks first`() = runComposeTest {
        val events = mutableListOf<LiveMailEvent>()
        val trash = list.copy(folder = MailFolder("Trash", "Trash"), trashFolder = "Trash", messages = emptyList())
        setContent { ThunderbirdBoltTheme { LiveMailScreen(trash, onEvent = events::add) } }
        onNodeWithContentDescription("More options").performClick()
        onNodeWithText("Empty Trash").performClick()
        assertThat(events).isEmpty()
        onNodeWithText("Confirm empty trash").assertIsDisplayed()
    }

    @Test
    fun `the overflow entries follow the open list`() {
        val requests = mutableListOf<FolderActionRequest>()
        val events = mutableListOf<LiveMailEvent>()

        fun LiveMailState.labelsOf(canonical: Boolean) =
            listMenuEntries(labels, canonical, requests::add, events::add).map { it.label }

        assertThat(list.labelsOf(canonical = true)).isEqualTo(listOf(SELECT_ALL, "Mark All Read", SYNC_FOLDER))
        // the plain list has no long press to start selecting
        assertThat(list.labelsOf(canonical = false))
            .isEqualTo(listOf(SELECT_ALL, SELECT_MESSAGES, "Mark All Read", SYNC_FOLDER))
        // nothing unread, nothing listed: only sync is left
        assertThat(list.copy(messages = emptyList()).labelsOf(canonical = true)).isEqualTo(listOf(SYNC_FOLDER))
        // an empty Spam folder offers Empty Spam
        val spam = list.copy(folder = MailFolder("Junk", "Junk"), spamFolder = "Junk", messages = emptyList())
        assertThat(spam.labelsOf(canonical = true)).isEqualTo(listOf("Empty Spam", SYNC_FOLDER))
        // a selection already started is filled, not restarted
        list.copy(selection = list.selection.copy(active = true))
            .listMenuEntries(labels, true, requests::add, events::add).first().onClick()
        spam.listMenuEntries(labels, true, requests::add, events::add).first().onClick()
        assertThat(events).isEqualTo(listOf<LiveMailEvent>(LiveMailEvent.Selection(MailSelectionAction.All)))
        assertThat(requests).isEqualTo(listOf(FolderActionRequest.EmptySpam))
    }

    @Test
    fun `the compose button floats at the list's bottom end and writes a message`() = runComposeTest {
        var composed = 0
        setContent {
            ThunderbirdBoltTheme {
                Box(Modifier.size(400.dp, 800.dp).testTag("screen")) {
                    LiveMailScreen(list, onCompose = { composed++ }) {}
                }
            }
        }
        val root = onNodeWithTag("screen").getBoundsInRoot()
        val button = onNodeWithContentDescription(WRITE_MESSAGE).assertIsDisplayed().getBoundsInRoot()
        assertThat(button.right - button.left).isEqualTo(56.dp)
        assertThat(button.bottom - button.top).isEqualTo(56.dp)
        assertThat(root.right - button.right).isEqualTo(16.dp)
        assertThat(root.bottom - button.bottom).isEqualTo(16.dp)
        onNodeWithContentDescription(WRITE_MESSAGE).performClick()
        assertThat(composed).isEqualTo(1)
    }

    @Test
    fun `a search results page keeps the compose button and drops the search icon`() = runComposeTest {
        setContent { ThunderbirdBoltTheme { LiveMailScreen(list.copy(query = "needle"), onCompose = {}) {} } }
        onNodeWithText("Search results").assertIsDisplayed()
        onNodeWithContentDescription("Search").assertDoesNotExist()
        onNodeWithContentDescription(WRITE_MESSAGE).assertIsDisplayed()
    }

    @Test
    fun `an account with no folders yet says how to fetch them`() = runComposeTest {
        setContent { ThunderbirdBoltTheme { LiveMailScreen(list.copy(folder = null, messages = emptyList())) {} } }
        onNodeWithText(NO_FOLDERS_YET).assertIsDisplayed()
        onNodeWithContentDescription("Sync").assertIsEnabled()
    }
}
