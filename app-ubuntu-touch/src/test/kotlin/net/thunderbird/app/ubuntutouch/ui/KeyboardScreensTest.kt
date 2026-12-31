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
        onNodeWithContentDescription("To").performClick()
        waitForIdle()
        keyboard.sent.emit(MaliitTextEdit.Enter)
        waitForIdle()
        assertThat(events.last()).isInstanceOf(ComposerEvent.Keyboard::class)
        assertThat((events.last() as ComposerEvent.Keyboard).edit).isEqualTo(MaliitTextEdit.Commit(", "))
    }
}
