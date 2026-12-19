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

const val MESSAGE_LIST_ACTION_DIALOG_TEST_TAG = "MessageListActionConfirmation"
const val MESSAGE_LIST_ACTION_DIALOG_CONFIRM_TEST_TAG = "MessageListActionConfirmation_Confirm"
const val MESSAGE_LIST_ACTION_DIALOG_CANCEL_TEST_TAG = "MessageListActionConfirmation_Cancel"

/** The two folders whose content Thunderbird's "Empty ..." menu items delete for good. */
enum class EmptyFolderKind { Trash, Spam }

/**
 * Which "empty" action the open folder offers, as in Thunderbird's message list menu: Empty Trash only while the
 * account's Trash folder is open, Empty Spam only while its Spam folder is open, nothing anywhere else. A role the
 * account has not set never matches.
 */
fun emptyFolderKind(openFolder: String?, trashFolder: String?, spamFolder: String?): EmptyFolderKind? = when {
    openFolder == null -> null
    openFolder == trashFolder -> EmptyFolderKind.Trash
    openFolder == spamFolder -> EmptyFolderKind.Spam
    else -> null
}

/**
 * Whether messages of [openFolder] can be reported as spam: the account has a Spam folder and the messages are not
 * already in it (Thunderbird hides the action in both cases).
 */
fun canReportSpam(openFolder: String?, spamFolder: String?): Boolean =
    spamFolder != null && openFolder != null && openFolder != spamFolder

/** Whether [this] asks the user before [action], as set in Thunderbird's confirm actions setting. */
fun MessageListPreferences?.confirms(action: ActionRequiringUserConfirmation): Boolean =
    this?.actionRequiringUserConfirmation.orEmpty().contains(action)

/** Reporting spam waits for confirmation when the "confirm spam" setting is on. */
fun MessageListPreferences?.needsSpamConfirmation(): Boolean = confirms(ActionRequiringUserConfirmation.Spam)

/** Mark all as read waits for confirmation when the "confirm mark all read" setting is on. */
fun MessageListPreferences?.needsMarkAllReadConfirmation(): Boolean =
    confirms(ActionRequiringUserConfirmation.MarkAllRead)

/** The messages [this] event would report as spam (toolbar or spam swipe), or `null` when it is not a spam event. */
fun MessageListEvent.spammedMessages(): List<MessageItemUi>? = when (this) {
    is RefileEvent.SpamMessages -> messages
    is MessageItemEvent.OnSwipeMessage -> listOf(message).takeIf { swipeAction == SwipeAction.Spam }
    else -> null
}

/** The spam [event] must wait for confirmation under [preferences]: the messages it would report, else `null`. */
fun pendingSpamConfirmation(event: MessageListEvent, preferences: MessageListPreferences?): List<MessageItemUi>? =
    event.spammedMessages()?.takeIf { it.isNotEmpty() && preferences.needsSpamConfirmation() }

/** Text of a folder or spam confirmation; hosts pass their localised strings. */
data class MessageListActionConfirmationLabels(
    val title: String,
    val message: String,
    val confirm: String = "Yes",
    val cancel: String = "No",
)

/** Thunderbird's yes/no confirmation dialog for list level actions (spam, mark all read, empty Trash or Spam). */
@Composable
fun MessageListActionConfirmationDialog(
    labels: MessageListActionConfirmationLabels,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BasicDialog(
        headlineText = labels.title,
        supportingText = labels.message,
        onDismissRequest = onDismiss,
        content = null,
        buttons = {
            ButtonText(
                text = labels.cancel,
                onClick = onDismiss,
                modifier = Modifier.testTag(MESSAGE_LIST_ACTION_DIALOG_CANCEL_TEST_TAG),
            )
            ButtonText(
                text = labels.confirm,
                onClick = onConfirm,
                modifier = Modifier.testTag(MESSAGE_LIST_ACTION_DIALOG_CONFIRM_TEST_TAG),
            )
        },
        modifier = modifier.testTag(MESSAGE_LIST_ACTION_DIALOG_TEST_TAG),
    )
}
