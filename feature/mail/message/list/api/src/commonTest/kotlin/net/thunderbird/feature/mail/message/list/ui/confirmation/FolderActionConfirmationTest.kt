package net.thunderbird.feature.mail.message.list.ui.confirmation

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlin.test.Test
import kotlinx.collections.immutable.persistentSetOf
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import net.thunderbird.core.common.action.SwipeAction
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListDateTimeFormat
import net.thunderbird.core.preference.display.visualSettings.message.list.UiDensity
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.message.list.preferences.ActionRequiringUserConfirmation
import net.thunderbird.feature.mail.message.list.preferences.MessageListPreferences
import net.thunderbird.feature.mail.message.list.ui.event.MessageItemEvent
import net.thunderbird.feature.mail.message.list.ui.event.RefileEvent
import net.thunderbird.feature.mail.message.list.ui.state.Account
import net.thunderbird.feature.mail.message.list.ui.state.ComposedAddressUi
import net.thunderbird.feature.mail.message.list.ui.state.MessageItemUi

class FolderActionConfirmationTest : ComposeUiTestHarness() {
    private val message = MessageItemUi(
        state = MessageItemUi.State.Read,
        id = "1",
        messageReference = "1",
        account = Account(AccountIdFactory.create(), Color.Blue),
        senders = ComposedAddressUi("Sender"),
        subject = "Subject",
        excerpt = "",
        formattedReceivedAt = "",
        hasAttachments = false,
        starred = false,
        encrypted = false,
        answered = false,
        forwarded = false,
        selected = false,
    )

    private fun preferences(vararg actions: ActionRequiringUserConfirmation) = MessageListPreferences(
        density = UiDensity.Default,
        groupConversations = false,
        showCorrespondentNames = true,
        showMessageAvatar = false,
        showFavouriteButton = true,
        senderAboveSubject = true,
        excerptLines = 0,
        dateTimeFormat = MessageListDateTimeFormat.Contextual,
        actionRequiringUserConfirmation = persistentSetOf(*actions),
    )

    @Test
    fun `empty is offered only in the Trash and Spam folders`() {
        assertThat(emptyFolderKind("Trash", "Trash", "Junk")).isEqualTo(EmptyFolderKind.Trash)
        assertThat(emptyFolderKind("Junk", "Trash", "Junk")).isEqualTo(EmptyFolderKind.Spam)
        assertThat(emptyFolderKind("INBOX", "Trash", "Junk")).isNull()
        assertThat(emptyFolderKind(null, "Trash", "Junk")).isNull()
        assertThat(emptyFolderKind("INBOX", null, null)).isNull()
    }

    @Test
    fun `spam is hidden without a Spam folder and inside it`() {
        assertThat(canReportSpam("INBOX", "Junk")).isEqualTo(true)
        assertThat(canReportSpam("INBOX", null)).isEqualTo(false)
        assertThat(canReportSpam("Junk", "Junk")).isEqualTo(false)
        assertThat(canReportSpam(null, "Junk")).isEqualTo(false)
    }

    @Test
    fun `a spam swipe is held like the toolbar action and other swipes are not`() {
        val on = preferences(ActionRequiringUserConfirmation.Spam)
        assertThat(pendingSpamConfirmation(MessageItemEvent.OnSwipeMessage(message, SwipeAction.Spam), on))
            .isEqualTo(listOf(message))
        assertThat(pendingSpamConfirmation(MessageItemEvent.OnSwipeMessage(message, SwipeAction.Spam), preferences()))
            .isNull()
        assertThat(pendingSpamConfirmation(MessageItemEvent.OnSwipeMessage(message, SwipeAction.Archive), on)).isNull()
    }

    @Test
    fun `spam waits for confirmation only when the setting is on`() {
        val event = RefileEvent.SpamMessages(message)
        assertThat(pendingSpamConfirmation(event, preferences())).isNull()
        assertThat(pendingSpamConfirmation(event, null)).isNull()
        assertThat(pendingSpamConfirmation(event, preferences(ActionRequiringUserConfirmation.Spam)))
            .isEqualTo(listOf(message))
        assertThat(
            pendingSpamConfirmation(
                RefileEvent.SpamMessages(emptyList()),
                preferences(ActionRequiringUserConfirmation.Spam),
            ),
        ).isNull()
        assertThat(
            pendingSpamConfirmation(
                RefileEvent.ArchiveMessages(message),
                preferences(ActionRequiringUserConfirmation.Spam),
            ),
        ).isNull()
    }

    @Test
    fun `mark all read waits for confirmation only when the setting is on`() {
        assertThat(preferences().needsMarkAllReadConfirmation()).isEqualTo(false)
        assertThat(null.needsMarkAllReadConfirmation()).isEqualTo(false)
        assertThat(preferences(ActionRequiringUserConfirmation.MarkAllRead).needsMarkAllReadConfirmation())
            .isEqualTo(true)
        assertThat(preferences(ActionRequiringUserConfirmation.Spam).needsMarkAllReadConfirmation()).isEqualTo(false)
    }

    @Test
    fun `the dialog confirms and cancels`() = runComposeTest {
        var confirmed = 0
        var dismissed = 0
        setContent {
            ThunderbirdBoltTheme {
                MessageListActionConfirmationDialog(
                    labels = MessageListActionConfirmationLabels("Title", "Really?"),
                    onConfirm = { confirmed++ },
                    onDismiss = { dismissed++ },
                )
            }
        }
        onNodeWithTag(MESSAGE_LIST_ACTION_DIALOG_TEST_TAG).assertIsDisplayed()
        onNodeWithTag(MESSAGE_LIST_ACTION_DIALOG_CANCEL_TEST_TAG).performClick()
        onNodeWithTag(MESSAGE_LIST_ACTION_DIALOG_CONFIRM_TEST_TAG).performClick()
        assertThat(dismissed).isEqualTo(1)
        assertThat(confirmed).isEqualTo(1)
    }
}
