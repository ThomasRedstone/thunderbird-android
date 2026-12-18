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

class MessageListConfirmationTest : ComposeUiTestHarness() {
    private val plain = item("plain", starred = false)
    private val starred = item("starred", starred = true)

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
    fun `no setting asks nothing`() {
        assertThat(listOf(plain, starred).needsDeleteConfirmation(preferences())).isEqualTo(false)
        assertThat(listOf(plain).needsDeleteConfirmation(null)).isEqualTo(false)
    }

    @Test
    fun `confirm delete asks for every delete but not for nothing`() {
        val prefs = preferences(ActionRequiringUserConfirmation.Delete)
        assertThat(listOf(plain).needsDeleteConfirmation(prefs)).isEqualTo(true)
        assertThat(emptyList<MessageItemUi>().needsDeleteConfirmation(prefs)).isEqualTo(false)
    }

    @Test
    fun `confirm delete starred asks only when a starred message is deleted`() {
        val prefs = preferences(ActionRequiringUserConfirmation.DeleteStarred)
        assertThat(listOf(plain).needsDeleteConfirmation(prefs)).isEqualTo(false)
        assertThat(listOf(plain, starred).needsDeleteConfirmation(prefs)).isEqualTo(true)
    }

    @Test
    fun `other confirmations do not gate delete`() {
        val prefs = preferences(ActionRequiringUserConfirmation.Spam, ActionRequiringUserConfirmation.MarkAllRead)
        assertThat(listOf(starred).needsDeleteConfirmation(prefs)).isEqualTo(false)
    }

    @Test
    fun `list delete and swipe delete are held, other events are not`() {
        val prefs = preferences(ActionRequiringUserConfirmation.Delete)
        assertThat(pendingDeleteConfirmation(RefileEvent.DeleteMessages(listOf(plain, starred)), prefs))
            .isEqualTo(listOf(plain, starred))
        assertThat(pendingDeleteConfirmation(MessageItemEvent.OnSwipeMessage(plain, SwipeAction.Delete), prefs))
            .isEqualTo(listOf(plain))
        assertThat(pendingDeleteConfirmation(MessageItemEvent.OnSwipeMessage(plain, SwipeAction.Archive), prefs))
            .isNull()
        assertThat(pendingDeleteConfirmation(RefileEvent.ArchiveMessages(listOf(plain)), prefs)).isNull()
        assertThat(pendingDeleteConfirmation(RefileEvent.DeleteMessages(listOf(plain)), preferences())).isNull()
    }

    @Test
    fun `dialog confirms or cancels`() = runComposeTest {
        var confirmed = 0
        var dismissed = 0
        setContent {
            ThunderbirdBoltTheme {
                MessageListDeleteConfirmationDialog(count = 3, onConfirm = { confirmed++ }, onDismiss = { dismissed++ })
            }
        }
        onNodeWithText("Do you really want to delete 3 messages?").assertIsDisplayed()
        onNodeWithTag(MESSAGE_LIST_DELETE_DIALOG_CANCEL_TEST_TAG).performClick()
        onNodeWithTag(MESSAGE_LIST_DELETE_DIALOG_CONFIRM_TEST_TAG).performClick()
        assertThat(confirmed).isEqualTo(1)
        assertThat(dismissed).isEqualTo(1)
    }

    private fun item(id: String, starred: Boolean) = MessageItemUi(
        state = MessageItemUi.State.Read,
        id = id,
        messageReference = id,
        account = Account(AccountIdFactory.create(), Color.Blue),
        senders = ComposedAddressUi("Sender"),
        subject = "Subject $id",
        excerpt = "",
        formattedReceivedAt = "",
        hasAttachments = false,
        starred = starred,
        encrypted = false,
        answered = false,
        forwarded = false,
        selected = false,
    )
}
