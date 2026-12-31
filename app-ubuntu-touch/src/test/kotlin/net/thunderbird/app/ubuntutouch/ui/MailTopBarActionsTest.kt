package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlinx.collections.immutable.persistentListOf
import net.thunderbird.app.ubuntutouch.MailContent
import net.thunderbird.app.ubuntutouch.MailFolder
import net.thunderbird.app.ubuntutouch.MailSummary
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Test

/** The folder page's actions live in the top bar, as Thunderbird's message list toolbar has them. */
class MailTopBarActionsTest : ComposeUiTestHarness() {
    private val list = LiveMailState(
        emptyList(),
        account = AccountIdFactory.create(),
        folder = MailFolder("INBOX", "Inbox"),
        messages = listOf(MailSummary("1", "Fixture", "Sender", true)),
    )

    @Test
    fun `the list's top bar syncs the folder and opens the drawer`() = runComposeTest {
        val events = mutableListOf<LiveMailEvent>()
        var drawer = 0
        setContent {
            ThunderbirdBoltTheme { LiveMailScreen(list, openNavigation = { drawer++ }, onEvent = events::add) }
        }
        onNodeWithContentDescription("Sync").assertIsEnabled().performClick()
        onNodeWithContentDescription("Open navigation").performClick()
        onNodeWithContentDescription("Navigate up").assertDoesNotExist()
        assertThat(events).isEqualTo(listOf<LiveMailEvent>(LiveMailEvent.Refresh))
        assertThat(drawer).isEqualTo(1)
    }

    @Test
    fun `a message's top bar goes back up to its list`() = runComposeTest {
        val events = mutableListOf<LiveMailEvent>()
        val reader = list.copy(content = MailContent(list.messages.single(), "Body", true))
        setContent { ThunderbirdBoltTheme { LiveMailScreen(reader, openNavigation = {}, onEvent = events::add) } }
        onNodeWithContentDescription("Navigate up").assertIsEnabled().performClick()
        assertThat(events).isEqualTo(listOf<LiveMailEvent>(LiveMailEvent.Back))
    }

    @Test
    fun `the overflow menu offers its entries`() = runComposeTest {
        var opened = 0
        setContent {
            ThunderbirdBoltTheme {
                LiveMailScreen(list, menu = persistentListOf(MailMenuEntry("Move / copy history") { opened++ })) {}
            }
        }
        onNodeWithContentDescription("More options").performClick()
        onNodeWithText("Move / copy history").performClick()
        assertThat(opened).isEqualTo(1)
    }

    @Test
    fun `an account with no folders yet says how to fetch them`() = runComposeTest {
        setContent { ThunderbirdBoltTheme { LiveMailScreen(list.copy(folder = null, messages = emptyList())) {} } }
        onNodeWithText(NO_FOLDERS_YET).assertIsDisplayed()
        onNodeWithContentDescription("Sync").assertIsEnabled()
    }
}
