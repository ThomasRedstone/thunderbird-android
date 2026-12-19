package net.thunderbird.app.ubuntutouch

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import assertk.assertThat
import assertk.assertions.isEqualTo
import net.thunderbird.app.composition.appCompositionDiModule
import net.thunderbird.app.ubuntutouch.settings.UtMessageListSettings
import net.thunderbird.app.ubuntutouch.ui.LiveMailScreen
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.message.list.ui.MessageListContract
import net.thunderbird.feature.mail.message.list.ui.state.MessageListState
import org.junit.Test
import org.koin.dsl.koinApplication

class MessageRowDisplayTest : ComposeUiTestHarness() {
    private val state = LiveMailState(
        accounts = emptyList(),
        account = AccountIdFactory.create(),
        folder = MailFolder("INBOX", "Inbox"),
        messages = listOf(
            MailSummary(
                "uid-1",
                "Cached subject",
                "Alice Example",
                unread = true,
                preview = "Cached preview words",
                senderAddress = "alice@example.org",
            ),
        ),
    )

    @Test
    fun `preview lines default to Thunderbird's two and carry the cached preview`() {
        val list = checkNotNull(state.canonicalMessageList())

        assertThat(list.preferences.excerptLines).isEqualTo(2)
        assertThat(list.messages.single().excerpt).isEqualTo("Cached preview words")
    }

    @Test
    fun `preview lines 0 hides the preview`() = runComposeTest {
        setContent { PreviewHost(0) }
        onNodeWithText("Cached preview words", substring = true).assertDoesNotExist()
        onNodeWithText("Cached subject").assertIsDisplayed()
    }

    @Test
    fun `preview lines 1 and 2 show the preview`() {
        listOf(1, 2).forEach { lines ->
            runComposeTest {
                setContent { PreviewHost(lines) }
                onNodeWithText("Cached preview words", substring = true).assertIsDisplayed()
            }
        }
    }

    @Test
    fun `correspondent names on show the name, off show the address`() {
        runComposeTest {
            setContent { PreviewHost(2, showNames = true) }
            onNodeWithText("Alice Example", substring = true).assertIsDisplayed()
            onNodeWithText("alice@example.org", substring = true).assertDoesNotExist()
        }
        runComposeTest {
            setContent { PreviewHost(2, showNames = false) }
            onNodeWithText("alice@example.org", substring = true).assertIsDisplayed()
            onNodeWithText("Alice Example", substring = true).assertDoesNotExist()
        }
    }

    @Test
    fun `the unread background setting reaches the list preferences`() {
        assertThat(checkNotNull(state.canonicalMessageList()).preferences.colorizeBackgroundWhenRead).isEqualTo(false)
        val on = UtMessageListSettings(backgroundAsUnreadIndicator = true)
        assertThat(checkNotNull(state.canonicalMessageList(on)).preferences.colorizeBackgroundWhenRead).isEqualTo(true)
    }

    @Composable
    private fun PreviewHost(lines: Int, showNames: Boolean = true) {
        val renderer = koinApplication { modules(appCompositionDiModule) }.koin
            .get<MessageListContract.MessageListScreenRenderer>()
        val options = UtMessageListSettings(previewLines = lines, showCorrespondentNames = showNames)
        ThunderbirdBoltTheme {
            LiveMailScreen(
                state,
                messageListRenderer = renderer,
                canonicalState = state.canonicalMessageList(options) as MessageListState,
                onCanonicalEvent = {},
                onEvent = {},
            )
        }
    }
}
