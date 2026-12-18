package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.TextFieldValue
import assertk.assertThat
import assertk.assertions.isEqualTo
import com.fsck.k9.message.QuotedTextMode
import net.thunderbird.app.ubuntutouch.ComposeField
import net.thunderbird.app.ubuntutouch.ComposerEvent
import net.thunderbird.app.ubuntutouch.ComposerState
import net.thunderbird.app.ubuntutouch.OutgoingMail
import net.thunderbird.app.ubuntutouch.OutgoingState
import net.thunderbird.app.ubuntutouch.SentCopy
import net.thunderbird.app.ubuntutouch.SentCopyState
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.message.composer.ui.CcBccVisibility
import net.thunderbird.feature.mail.message.composer.ui.IdentityOption
import org.junit.Test

class ComposerScreenTest : ComposeUiTestHarness() {
    @Test
    fun `send cancellation leaves the outcome pending and prevents a second click`() = runComposeTest {
        val state = mutableStateOf(
            ComposerState(
                emptyList(),
                account = AccountIdFactory.create(),
                selected = draft(OutgoingState.QUEUED),
                busy = true,
                canCancel = true,
            ),
        )
        var event: ComposerEvent? = null
        setContent {
            ThunderbirdBoltTheme {
                ComposerScreen(state.value, {
                    event = it
                    state.value = state.value.copy(cancelling = true)
                }, null)
            }
        }
        onNodeWithText("Cancel sending").performClick()
        assertThat(event).isEqualTo(ComposerEvent.Cancel)
        onNodeWithText("Cancel sending").assertIsNotEnabled()
        onNodeWithText("Send now").assertIsNotEnabled()
        onNodeWithText("Back").assertIsNotEnabled()
    }

    @Test
    fun `composer edits recipients and offers offline queue without a send action`() = runComposeTest {
        var event: ComposerEvent? = null
        val state = mutableStateOf(
            ComposerState(
                emptyList(),
                account = AccountIdFactory.create(),
                selected = draft(OutgoingState.DRAFT),
                fields = ComposeField.entries.associateWith { TextFieldValue("") },
            ),
        )
        setContent { ThunderbirdBoltTheme { ComposerScreen(state.value, { event = it }, null) } }
        onNodeWithText("To").performTextInput("recipient@example.invalid")
        assertThat((event as ComposerEvent.Change).field).isEqualTo(ComposeField.TO)
        onNodeWithText("Cc/Bcc").performClick()
        assertThat(event).isEqualTo(ComposerEvent.ExpandCcBcc)
        state.value = state.value.copy(ccBcc = CcBccVisibility().expanded())
        onNodeWithText("Cc").performTextInput("copy@example.invalid")
        assertThat((event as ComposerEvent.Change).field).isEqualTo(ComposeField.CC)
        onNodeWithText("Bcc").performTextInput("blind@example.invalid")
        assertThat((event as ComposerEvent.Change).field).isEqualTo(ComposeField.BCC)
        onNodeWithText("Queue message").performClick()
        assertThat(event).isEqualTo(ComposerEvent.Queue)
        onNodeWithText("Send now").assertDoesNotExist()
    }

    @Test
    fun `uncertain outcome shows duplicate risk before confirmation action`() = runComposeTest {
        var event: ComposerEvent? = null
        val state = ComposerState(
            emptyList(),
            account = AccountIdFactory.create(),
            selected = draft(OutgoingState.UNCERTAIN),
            confirmRetry = true,
        )
        setContent { ThunderbirdBoltTheme { ComposerScreen(state, { event = it }, null) } }
        onNodeWithText(
            "Sending again may deliver a duplicate. Do you want to send another attempt?",
        ).assertIsDisplayed()
        onNodeWithText("Keep uncertain").performClick()
        assertThat(event).isEqualTo(ComposerEvent.CancelRetry)
        onNodeWithText("Send again despite duplicate risk").performClick()
        assertThat(event).isEqualTo(ComposerEvent.ConfirmRetry)
        onNodeWithText("Send now").assertDoesNotExist()
    }

    @Test
    fun `queued message with earlier uncertainty still requires duplicate review`() = runComposeTest {
        var event: ComposerEvent? = null
        val state = ComposerState(
            emptyList(),
            account = AccountIdFactory.create(),
            selected = draft(OutgoingState.QUEUED).copy(hasUncertainAttempt = true),
        )
        setContent { ThunderbirdBoltTheme { ComposerScreen(state, { event = it }, null) } }
        onNodeWithText("Send now").assertDoesNotExist()
        onNodeWithText("Review retry").performClick()
        assertThat(event).isEqualTo(ComposerEvent.Retry)
    }

    @Test
    fun `recipient chips mark invalid entries and tapping one removes it from the field`() = runComposeTest {
        var event: ComposerEvent? = null
        val fields = ComposeField.entries.associateWith { TextFieldValue("") } +
            (ComposeField.TO to TextFieldValue("one@example.invalid, nobody, "))
        val state = ComposerState(
            emptyList(),
            account = AccountIdFactory.create(),
            selected = draft(OutgoingState.DRAFT),
            fields = fields,
        )
        setContent { ThunderbirdBoltTheme { ComposerScreen(state, { event = it }, null) } }
        onNodeWithText("nobody (invalid) · Remove").assertIsDisplayed()
        onNodeWithText("one@example.invalid · Remove").performClick()
        val change = event as ComposerEvent.Change
        assertThat(change.field).isEqualTo(ComposeField.TO)
        assertThat(change.value.text).isEqualTo("nobody, ")
    }

    @Test
    fun `from row lets the user pick another identity and the quote toggle reports its mode`() = runComposeTest {
        var event: ComposerEvent? = null
        val state = ComposerState(
            emptyList(),
            account = AccountIdFactory.create(),
            selected = draft(OutgoingState.DRAFT),
            fields = ComposeField.entries.associateWith { TextFieldValue("") },
            identities = listOf(
                IdentityOption("Jane", "jane@example.invalid"),
                IdentityOption(null, "work@example.invalid"),
            ),
            quoteMode = QuotedTextMode.SHOW,
        )
        setContent { ThunderbirdBoltTheme { ComposerScreen(state, { event = it }, null) } }
        onNodeWithText("From: Jane <jane@example.invalid>").performClick()
        onNodeWithText("work@example.invalid").performClick()
        assertThat(event).isEqualTo(ComposerEvent.Identity(1))
        onNodeWithText("Hide quoted text").performClick()
        assertThat(event).isEqualTo(ComposerEvent.QuotedText(QuotedTextMode.HIDE))
    }

    private fun draft(state: OutgoingState) = OutgoingMail(
        "fixture",
        "recipient@example.invalid",
        "Fixture",
        "Body",
        "<fixture@example.invalid>",
        state,
    )

    @Test
    fun `unconfirmed Sent copy offers search and explicit copy retry without a send action`() = runComposeTest {
        val state = mutableStateOf(
            ComposerState(
                emptyList(),
                account = AccountIdFactory.create(),
                selected = draft(OutgoingState.SENT),
                sentCopy = SentCopy("Sent", SentCopyState.UNKNOWN, null),
            ),
        )
        var event: ComposerEvent? = null
        setContent {
            ThunderbirdBoltTheme {
                ComposerScreen(state.value, {
                    event = it
                    if (it == ComposerEvent.ReviewCopy) state.value = state.value.copy(confirmCopy = true)
                }, null)
            }
        }
        onNodeWithText("Check Sent folder").performScrollTo().performClick()
        assertThat(event).isEqualTo(ComposerEvent.FileSent)
        onNodeWithText("Review saving another copy").performScrollTo().performClick()
        onNodeWithText("Save copy despite duplicate risk").performScrollTo().performClick()
        assertThat(event).isEqualTo(ComposerEvent.ConfirmCopy)
        onNodeWithText("Send now").assertDoesNotExist()
        onNodeWithText("Retry sending").assertDoesNotExist()
    }
}
