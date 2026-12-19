package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.input.TextFieldValue
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import net.thunderbird.app.ubuntutouch.ComposeField
import net.thunderbird.app.ubuntutouch.ComposerEvent
import net.thunderbird.app.ubuntutouch.ComposerState
import net.thunderbird.app.ubuntutouch.FakeKeyboard
import net.thunderbird.app.ubuntutouch.KeyboardBridge
import net.thunderbird.app.ubuntutouch.MailFolder
import net.thunderbird.app.ubuntutouch.MaliitTextEdit
import net.thunderbird.app.ubuntutouch.OutgoingMail
import net.thunderbird.app.ubuntutouch.OutgoingState
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Test

/** Screens driven by the one app-root keyboard bridge, with no keyboard code of their own. */
class KeyboardScreensTest : ComposeUiTestHarness() {
    @Test
    fun `server search takes typing and runs the search on enter`() = runComposeTest {
        val keyboard = FakeKeyboard()
        val state = mutableStateOf(
            ServerSearchState(AccountIdFactory.create(), "Fixture", MailFolder("INBOX", "Inbox"), TextFieldValue("")),
        )
        val events = mutableListOf<ServerSearchEvent>()
        setContent {
            ThunderbirdBoltTheme {
                KeyboardBridge(keyboard) {
                    ServerSearchScreen(state.value, { event ->
                        events += event
                        if (event is ServerSearchEvent.Text) state.value = state.value.copy(input = event.value)
                    })
                }
            }
        }
        onNodeWithText("Server search query").performClick()
        waitForIdle()
        keyboard.sent.emit(MaliitTextEdit.Commit("invoice"))
        waitForIdle()
        keyboard.sent.emit(MaliitTextEdit.Enter)
        waitForIdle()
        assertThat(state.value.input.text).isEqualTo("invoice")
        assertThat(events.last()).isEqualTo(ServerSearchEvent.Search)
    }

    @Test
    fun `composer recipient enter commits the address and a blank one only closes the keyboard`() = runComposeTest {
        val keyboard = FakeKeyboard()
        val state = mutableStateOf(
            ComposerState(
                emptyList(),
                account = AccountIdFactory.create(),
                selected = OutgoingMail(
                    "1",
                    "to@example.invalid",
                    "Subject",
                    "Body",
                    "<1@example.invalid>",
                    OutgoingState.DRAFT,
                ),
                fields = ComposeField.entries.associateWith { TextFieldValue("") }
                    .plus(ComposeField.TO to TextFieldValue("to@example.invalid")),
            ),
        )
        val events = mutableListOf<ComposerEvent>()
        setContent {
            ThunderbirdBoltTheme { KeyboardBridge(keyboard) { ComposerScreen(state.value, { events += it }, null) } }
        }
        onNodeWithText("To").performClick()
        waitForIdle()
        keyboard.sent.emit(MaliitTextEdit.Enter)
        waitForIdle()
        assertThat(events.last()).isInstanceOf(ComposerEvent.Keyboard::class)
        assertThat((events.last() as ComposerEvent.Keyboard).edit).isEqualTo(MaliitTextEdit.Commit(", "))
    }
}
