package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.AnnotatedString
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import net.thunderbird.app.ubuntutouch.AccountField
import net.thunderbird.app.ubuntutouch.AccountSetupEvent
import net.thunderbird.app.ubuntutouch.AccountSetupState
import net.thunderbird.app.ubuntutouch.MailProviderPreset
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import org.junit.Test

class AccountSetupScreenTest : ComposeUiTestHarness() {
    @Test
    fun `scroll form enter masked password and cancel`() = runComposeTest {
        val state = mutableStateOf(AccountSetupState(emptyList(), editing = true))
        var cancelled = false
        setContent {
            ThunderbirdBoltTheme {
                AccountSetupScreen(state.value, { event ->
                    when (event) {
                        is AccountSetupEvent.Change -> state.value = state.value.copy(
                            fields = state.value.fields + (event.field to event.value),
                        )

                        AccountSetupEvent.Cancel -> cancelled = true

                        else -> Unit
                    }
                }, null)
            }
        }
        onNodeWithText("IMAP password").performScrollTo().performTextInput("fixture-secret")
        assertThat(state.value.text(AccountField.IMAP_PASSWORD)).isEqualTo("fixture-secret")
        onNodeWithText("IMAP password").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("•".repeat(14))),
        )
        onNodeWithText("IMAP password").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
        onNodeWithText("Cancel").performScrollTo().performClick()
        assertThat(cancelled).isTrue()
    }

    @Test
    fun `preset button fills servers and shows the app password hint`() = runComposeTest {
        val state = mutableStateOf(AccountSetupState(emptyList(), editing = true))
        setContent {
            ThunderbirdBoltTheme {
                AccountSetupScreen(state.value, { event ->
                    if (event is AccountSetupEvent.ApplyPreset) state.value = state.value.applyPreset(event.preset)
                }, null)
            }
        }
        onNodeWithText("Gmail").performScrollTo().performClick()
        assertThat(state.value.text(AccountField.IMAP_HOST)).isEqualTo("imap.gmail.com")
        onNodeWithText(MailProviderPreset.GMAIL.appPasswordHint).performScrollTo()
    }
}
