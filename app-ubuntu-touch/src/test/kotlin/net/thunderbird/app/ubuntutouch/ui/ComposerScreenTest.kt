package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import assertk.assertThat
import assertk.assertions.isEqualTo
import com.fsck.k9.message.QuotedTextMode
import net.thunderbird.app.ubuntutouch.ComposeField
import net.thunderbird.app.ubuntutouch.ComposerEvent
import net.thunderbird.app.ubuntutouch.ComposerState
import net.thunderbird.app.ubuntutouch.FromChoice
import net.thunderbird.app.ubuntutouch.OutgoingMail
import net.thunderbird.app.ubuntutouch.OutgoingState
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
        onNodeWithContentDescription("Back").assertIsNotEnabled()
    }

    @Test
    fun `composer edits recipients in flat rows and sends from the app bar`() = runComposeTest {
        var event: ComposerEvent? = null
        val state = mutableStateOf(editing())
        setContent { ThunderbirdBoltTheme { ComposerScreen(state.value, { event = it }, null) } }
        onNodeWithText("Compose").assertIsDisplayed()
        onNodeWithContentDescription("To").performTextInput("recipient@example.invalid")
        assertThat((event as ComposerEvent.Change).field).isEqualTo(ComposeField.TO)
        onNodeWithContentDescription("Cc/Bcc").performClick()
        assertThat(event).isEqualTo(ComposerEvent.ExpandCcBcc)
        state.value = state.value.copy(ccBcc = CcBccVisibility().expanded())
        onNodeWithContentDescription("Cc/Bcc").assertDoesNotExist()
        onNodeWithContentDescription("Cc").performTextInput("copy@example.invalid")
        assertThat((event as ComposerEvent.Change).field).isEqualTo(ComposeField.CC)
        onNodeWithContentDescription("Bcc").performTextInput("blind@example.invalid")
        assertThat((event as ComposerEvent.Change).field).isEqualTo(ComposeField.BCC)
        onNodeWithContentDescription("Subject").performTextInput("Hello")
        assertThat((event as ComposerEvent.Change).field).isEqualTo(ComposeField.SUBJECT)
        onNodeWithContentDescription("Send").performClick()
        assertThat(event).isEqualTo(ComposerEvent.Queue)
        onNodeWithText("Send now").assertDoesNotExist()
        onNodeWithContentDescription("Back").performClick()
        assertThat(event).isEqualTo(ComposerEvent.Back)
    }

    @Test
    fun `a reply is titled Reply`() = runComposeTest {
        val state = editing().copy(selected = draft(OutgoingState.DRAFT).copy(inReplyTo = "<original@example.invalid>"))
        setContent { ThunderbirdBoltTheme { ComposerScreen(state, {}, null) } }
        onNodeWithText("Reply").assertIsDisplayed()
        onNodeWithText("Compose").assertDoesNotExist()
    }

    @Test
    fun `attach is disabled where the app cannot pick files`() = runComposeTest {
        setContent { ThunderbirdBoltTheme { ComposerScreen(editing(), {}, null) } }
        onNodeWithContentDescription("Add attachment").assertIsNotEnabled()
        onNodeWithContentDescription("Send").assertIsEnabled()
    }

    @Test
    fun `the overflow saves, asks for a read receipt and discards only after confirmation`() = runComposeTest {
        val events = mutableListOf<ComposerEvent>()
        setContent { ThunderbirdBoltTheme { ComposerScreen(editing(), { events += it }, null) } }
        onNodeWithContentDescription("More options").performClick()
        onNodeWithText("Save as draft").performClick()
        assertThat(events.last()).isEqualTo(ComposerEvent.Save)
        onNodeWithContentDescription("More options").performClick()
        onNodeWithText("Read receipt", substring = true).performClick()
        assertThat(events.last()).isEqualTo(ComposerEvent.ReadReceipt(true))
        onNodeWithContentDescription("More options").performClick()
        onNodeWithText("Cc/Bcc").performClick()
        assertThat(events.last()).isEqualTo(ComposerEvent.ExpandCcBcc)
        onNodeWithContentDescription("More options").performClick()
        onNodeWithText("Discard").performClick()
        assertThat(events.size).isEqualTo(3)
        onNodeWithText("Discard message?").assertIsDisplayed()
        onNodeWithText("Discard").performClick()
        assertThat(events.last()).isEqualTo(ComposerEvent.Discard)
    }

    @Test
    fun `cancelling the discard question keeps the draft`() = runComposeTest {
        val events = mutableListOf<ComposerEvent>()
        setContent { ThunderbirdBoltTheme { ComposerScreen(editing(), { events += it }, null) } }
        onNodeWithContentDescription("More options").performClick()
        onNodeWithText("Discard").performClick()
        onNodeWithText("Cancel").performClick()
        onNodeWithText("Discard message?").assertDoesNotExist()
        assertThat(events).isEqualTo(emptyList<ComposerEvent>())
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
        onNodeWithText("Outbox").assertIsDisplayed()
        onNodeWithText("Send now").assertDoesNotExist()
        onNodeWithText("Review retry").performClick()
        assertThat(event).isEqualTo(ComposerEvent.Retry)
    }

    @Test
    fun `recipient chips mark invalid entries and tapping one removes it from the field`() = runComposeTest {
        var event: ComposerEvent? = null
        val state = editing(ComposeField.TO to "one@example.invalid, nobody, ")
        setContent { ThunderbirdBoltTheme { ComposerScreen(state, { event = it }, null) } }
        onNodeWithContentDescription("nobody (invalid) · Remove").assertIsDisplayed()
        onNodeWithContentDescription("one@example.invalid · Remove").performClick()
        val change = event as ComposerEvent.Change
        assertThat(change.field).isEqualTo(ComposeField.TO)
        assertThat(change.value.text).isEqualTo("nobody, ")
    }

    @Test
    fun `the From drop-down offers every account's identities and picks one`() = runComposeTest {
        var event: ComposerEvent? = null
        val account = AccountIdFactory.create()
        val other = AccountIdFactory.create()
        val state = editing().copy(
            account = account,
            identities = listOf(IdentityOption("Jane", "jane@example.invalid")),
            fromChoices = listOf(
                FromChoice(account, 0, IdentityOption("Jane", "jane@example.invalid")),
                FromChoice(other, 1, IdentityOption(null, "work@example.invalid", "Work")),
            ),
        )
        setContent { ThunderbirdBoltTheme { ComposerScreen(state, { event = it }, null) } }
        onNodeWithText("Jane <jane@example.invalid>").assertIsDisplayed()
        onNodeWithContentDescription("Choose From").performClick()
        onNodeWithText("work@example.invalid (Work)").performClick()
        assertThat(event).isEqualTo(ComposerEvent.FromAccount(other, 1))
    }

    @Test
    fun `without the account list the From drop-down picks among the draft account's identities`() = runComposeTest {
        var event: ComposerEvent? = null
        val state = editing().copy(
            identities = listOf(
                IdentityOption("Jane", "jane@example.invalid"),
                IdentityOption(null, "work@example.invalid"),
            ),
        )
        setContent { ThunderbirdBoltTheme { ComposerScreen(state, { event = it }, null) } }
        onNodeWithContentDescription("Choose From").performClick()
        onNodeWithText("work@example.invalid").performClick()
        assertThat(event).isEqualTo(ComposerEvent.Identity(1))
    }

    @Test
    fun `the quote sits in its own panel and editing either part keeps the other`() = runComposeTest {
        var event: ComposerEvent? = null
        val state = editing().copy(
            fields = editing().fields + (ComposeField.BODY to TextFieldValue(REPLY_BODY, TextRange(2))),
            quoteMode = QuotedTextMode.SHOW,
        )
        setContent { ThunderbirdBoltTheme { ComposerScreen(state, { event = it }, null) } }
        onNodeWithContentDescription("Message").performTextInput("!")
        assertThat((event as ComposerEvent.Change).value.text).isEqualTo("Hi!$QUOTE")
        onNodeWithContentDescription("Quoted text").performTextInput("> more\n")
        val quoteEdit = event as ComposerEvent.Change
        assertThat(quoteEdit.field).isEqualTo(ComposeField.BODY)
        assertThat(quoteEdit.value.text).isEqualTo("Hi\n\n> more\nOn Monday, Ann wrote:\n> Lunch?\n")
        onNodeWithText("Edit quoted text").assertDoesNotExist()
        onNodeWithContentDescription("Remove quoted text").performClick()
        assertThat(event).isEqualTo(ComposerEvent.QuotedText(QuotedTextMode.HIDE))
    }

    @Test
    fun `a removed quote can be included again and the body still carries it`() = runComposeTest {
        var event: ComposerEvent? = null
        val state = editing().copy(
            fields = editing().fields + (ComposeField.BODY to TextFieldValue(REPLY_BODY, TextRange(2))),
            quoteMode = QuotedTextMode.HIDE,
        )
        setContent { ThunderbirdBoltTheme { ComposerScreen(state, { event = it }, null) } }
        onNodeWithContentDescription("Quoted text").assertDoesNotExist()
        onNodeWithContentDescription("Message").performTextInput("!")
        assertThat((event as ComposerEvent.Change).value.text).isEqualTo("Hi!$QUOTE")
        onNodeWithText("Include quoted message").performClick()
        assertThat(event).isEqualTo(ComposerEvent.QuotedText(QuotedTextMode.SHOW))
    }

    @Test
    fun `an HTML quote is read-only until Edit quoted text`() = runComposeTest {
        var event: ComposerEvent? = null
        val state = editing().copy(
            fields = editing().fields + (ComposeField.BODY to TextFieldValue(REPLY_BODY)),
            quoteMode = QuotedTextMode.SHOW,
            quoteHtml = true,
        )
        setContent { ThunderbirdBoltTheme { ComposerScreen(state, { event = it }, null) } }
        onNodeWithContentDescription("Quoted text").assertDoesNotExist()
        onNodeWithText("Edit quoted text").performClick()
        assertThat(event).isEqualTo(ComposerEvent.EditQuote)
    }

    @Test
    fun `an accepted message says Thunderbird files the Sent copy and offers no send action`() = runComposeTest {
        val state = ComposerState(
            emptyList(),
            account = AccountIdFactory.create(),
            selected = draft(OutgoingState.SENT),
        )
        setContent { ThunderbirdBoltTheme { ComposerScreen(state, {}, null) } }
        onNodeWithText("Accepted by SMTP. Thunderbird files the Sent copy.").assertExists()
        onNodeWithText("Send now").assertDoesNotExist()
        onNodeWithText("Retry sending").assertDoesNotExist()
    }

    private fun editing(vararg text: Pair<ComposeField, String>) = ComposerState(
        emptyList(),
        account = AccountIdFactory.create(),
        selected = draft(OutgoingState.DRAFT),
        fields = ComposeField.entries.associateWith { TextFieldValue("") } +
            text.associate { (field, value) -> field to TextFieldValue(value) },
    )

    private fun draft(state: OutgoingState) = OutgoingMail(
        "fixture",
        "recipient@example.invalid",
        "Fixture",
        "Body",
        "<fixture@example.invalid>",
        state,
    )

    private companion object {
        const val QUOTE = "\n\nOn Monday, Ann wrote:\n> Lunch?\n"
        const val REPLY_BODY = "Hi$QUOTE"
    }
}
