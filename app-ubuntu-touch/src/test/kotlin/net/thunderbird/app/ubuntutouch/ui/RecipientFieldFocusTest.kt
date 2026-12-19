package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.input.TextFieldValue
import assertk.assertThat
import assertk.assertions.isTrue
import net.thunderbird.app.ubuntutouch.silentEngineLogger
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import net.thunderbird.feature.mail.message.composer.response.UserInputEmailAddressParser
import net.thunderbird.feature.mail.message.composer.ui.RecipientField
import net.thunderbird.feature.mail.message.composer.ui.UserInputRecipientTokenizer
import org.junit.Test

/** The composer shows the on-screen keyboard from a focus observer on the field; it must see the input's focus. */
class RecipientFieldFocusTest : ComposeUiTestHarness() {
    @Test
    fun `focusing the recipient input reaches the caller's focus observer`() = runComposeTest {
        val focused = mutableStateOf(false)
        setContent {
            ThunderbirdBoltTheme {
                RecipientField(
                    TextFieldValue(""),
                    {},
                    UserInputRecipientTokenizer(UserInputEmailAddressParser(silentEngineLogger)),
                    "To",
                    Modifier.onFocusChanged { if (it.isFocused) focused.value = true },
                )
            }
        }
        onNodeWithText("To").performClick()
        waitForIdle()
        assertThat(focused.value).isTrue()
    }
}
