package net.thunderbird.feature.mail.message.list.ui.confirmation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.organism.BasicDialog
import net.thunderbird.core.common.action.SwipeAction
import net.thunderbird.feature.mail.message.list.preferences.ActionRequiringUserConfirmation
import net.thunderbird.feature.mail.message.list.preferences.MessageListPreferences
import net.thunderbird.feature.mail.message.list.ui.event.MessageItemEvent
import net.thunderbird.feature.mail.message.list.ui.event.MessageListEvent
import net.thunderbird.feature.mail.message.list.ui.event.RefileEvent
import net.thunderbird.feature.mail.message.list.ui.state.MessageItemUi

const val MESSAGE_LIST_DELETE_DIALOG_TEST_TAG = "MessageListDeleteConfirmation"
const val MESSAGE_LIST_DELETE_DIALOG_CONFIRM_TEST_TAG = "MessageListDeleteConfirmation_Confirm"
const val MESSAGE_LIST_DELETE_DIALOG_CANCEL_TEST_TAG = "MessageListDeleteConfirmation_Cancel"

/**
 * The messages [this] event would delete, or `null` when it is not a delete: the bulk/toolbar delete event or a swipe
 * whose action is delete. These are the two ways the shared list deletes.
 */
fun MessageListEvent.deletedMessages(): List<MessageItemUi>? = when {
    this is RefileEvent.DeleteMessages -> messages
    this is MessageItemEvent.OnSwipeMessage && swipeAction == SwipeAction.Delete -> listOf(message)
    else -> null
}

/**
 * Whether deleting [this] needs the user's confirmation under [preferences], as in Thunderbird: when "confirm delete"
 * is on, or "confirm delete starred" is on and any of the messages is starred. An empty list never asks.
 */
fun List<MessageItemUi>.needsDeleteConfirmation(preferences: MessageListPreferences?): Boolean {
    val confirm = preferences?.actionRequiringUserConfirmation.orEmpty()
    return isNotEmpty() && (
        ActionRequiringUserConfirmation.Delete in confirm ||
            (ActionRequiringUserConfirmation.DeleteStarred in confirm && any { it.starred })
        )
}

/** The delete [event] must wait for confirmation under [preferences]: the messages it would delete, else `null`. */
fun pendingDeleteConfirmation(event: MessageListEvent, preferences: MessageListPreferences?): List<MessageItemUi>? =
    event.deletedMessages()?.takeIf { it.needsDeleteConfirmation(preferences) }

/** Text of the delete confirmation; hosts pass their localised strings ([message] gets the message count). */
data class MessageListDeleteConfirmationLabels(
    val title: String = "Confirm deletion",
    val message: (Int) -> String = { count ->
        if (count ==
            1
        ) {
            "Do you really want to delete this message?"
        } else {
            "Do you really want to delete $count messages?"
        }
    },
    val confirm: String = "Yes",
    val cancel: String = "No",
)

/** Thunderbird's confirm-delete dialog for the shared list, over [count] messages. */
@Composable
fun MessageListDeleteConfirmationDialog(
    count: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    labels: MessageListDeleteConfirmationLabels = MessageListDeleteConfirmationLabels(),
) {
    BasicDialog(
        headlineText = labels.title,
        supportingText = labels.message(count),
        onDismissRequest = onDismiss,
        content = null,
        buttons = {
            ButtonText(
                text = labels.cancel,
                onClick = onDismiss,
                modifier = Modifier.testTag(MESSAGE_LIST_DELETE_DIALOG_CANCEL_TEST_TAG),
            )
            ButtonText(
                text = labels.confirm,
                onClick = onConfirm,
                modifier = Modifier.testTag(MESSAGE_LIST_DELETE_DIALOG_CONFIRM_TEST_TAG),
            )
        },
        modifier = modifier.testTag(MESSAGE_LIST_DELETE_DIALOG_TEST_TAG),
    )
}
