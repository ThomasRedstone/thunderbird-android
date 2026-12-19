package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import net.thunderbird.app.ubuntutouch.FolderActionRequest
import net.thunderbird.app.ubuntutouch.FolderActions
import net.thunderbird.app.ubuntutouch.event
import net.thunderbird.app.ubuntutouch.needsConfirmation
import net.thunderbird.app.ubuntutouch.request
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_action_empty_spam
import net.thunderbird.app.ubuntutouch.resources.ut_action_empty_trash
import net.thunderbird.app.ubuntutouch.resources.ut_action_mark_all_read
import net.thunderbird.app.ubuntutouch.resources.ut_action_mark_read
import net.thunderbird.app.ubuntutouch.resources.ut_action_mark_unread
import net.thunderbird.app.ubuntutouch.resources.ut_action_remove_star
import net.thunderbird.app.ubuntutouch.resources.ut_action_spam
import net.thunderbird.app.ubuntutouch.resources.ut_action_star
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_delete_many
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_delete_no
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_delete_one
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_delete_title
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_delete_yes
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_empty_spam_message
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_empty_spam_title
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_empty_trash_message
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_empty_trash_title
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_mark_all_read_message
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_mark_all_read_title
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_spam_many
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_spam_one
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_spam_title
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.feature.mail.message.list.preferences.MessageListPreferences
import net.thunderbird.feature.mail.message.list.ui.component.organism.MessageListSelectionLabels
import net.thunderbird.feature.mail.message.list.ui.confirmation.MessageListActionConfirmationDialog
import net.thunderbird.feature.mail.message.list.ui.confirmation.MessageListActionConfirmationLabels
import net.thunderbird.feature.mail.message.list.ui.confirmation.MessageListDeleteConfirmationDialog
import net.thunderbird.feature.mail.message.list.ui.confirmation.MessageListDeleteConfirmationLabels
import net.thunderbird.feature.mail.message.list.ui.confirmation.pendingDeleteConfirmation
import net.thunderbird.feature.mail.message.list.ui.confirmation.pendingSpamConfirmation
import net.thunderbird.feature.mail.message.list.ui.event.MessageListEvent
import org.jetbrains.compose.resources.stringResource

const val FOLDER_ACTION_MARK_ALL_READ_TEST_TAG = "folder-action-mark-all-read"
const val FOLDER_ACTION_EMPTY_TEST_TAG = "folder-action-empty"

/** The folder actions with their confirmation: mark all read asks by setting, every empty always asks. */
@Composable
internal fun FolderActionBar(
    actions: FolderActions,
    preferences: MessageListPreferences?,
    onFolderAction: (LiveMailEvent) -> Unit,
) {
    var pending by remember { mutableStateOf<FolderActionRequest?>(null) }
    FolderActionButtons(actions, onRequest = { request ->
        if (request.needsConfirmation(preferences)) pending = request else onFolderAction(request.event())
    })
    pending?.let { request ->
        FolderActionConfirmationDialog(
            request = request,
            onConfirm = {
                pending = null
                onFolderAction(request.event())
            },
            onDismiss = { pending = null },
        )
    }
}

/** The open folder's own actions as in Thunderbird's list menu: mark all read, and Empty Trash or Empty Spam. */
@Composable
internal fun FolderActionButtons(
    actions: FolderActions,
    onRequest: (FolderActionRequest) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!actions.any) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (actions.markAllRead) {
            ButtonText(
                stringResource(Res.string.ut_action_mark_all_read),
                { onRequest(FolderActionRequest.MarkAllRead) },
                Modifier.testTag(FOLDER_ACTION_MARK_ALL_READ_TEST_TAG),
            )
        }
        actions.empty?.let { kind ->
            val label = when (kind.request()) {
                FolderActionRequest.EmptySpam -> stringResource(Res.string.ut_action_empty_spam)
                else -> stringResource(Res.string.ut_action_empty_trash)
            }
            ButtonText(label, { onRequest(kind.request()) }, Modifier.testTag(FOLDER_ACTION_EMPTY_TEST_TAG))
        }
    }
}

/** Thunderbird's confirm-spam dialog for [count] messages. */
@Composable
internal fun SpamConfirmationDialog(count: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val message = if (count == 1) {
        stringResource(Res.string.ut_confirm_spam_one)
    } else {
        stringResource(Res.string.ut_confirm_spam_many, count)
    }
    MessageListActionConfirmationDialog(
        labels = MessageListActionConfirmationLabels(
            title = stringResource(Res.string.ut_confirm_spam_title),
            message = message,
            confirm = stringResource(Res.string.ut_confirm_delete_yes),
            cancel = stringResource(Res.string.ut_confirm_delete_no),
        ),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

/** The confirmation Thunderbird asks before mark all read, Empty Trash and Empty Spam. */
@Composable
internal fun FolderActionConfirmationDialog(
    request: FolderActionRequest,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val (title, message) = when (request) {
        FolderActionRequest.MarkAllRead ->
            stringResource(Res.string.ut_confirm_mark_all_read_title) to
                stringResource(Res.string.ut_confirm_mark_all_read_message)

        FolderActionRequest.EmptyTrash ->
            stringResource(Res.string.ut_confirm_empty_trash_title) to
                stringResource(Res.string.ut_confirm_empty_trash_message)

        FolderActionRequest.EmptySpam ->
            stringResource(Res.string.ut_confirm_empty_spam_title) to
                stringResource(Res.string.ut_confirm_empty_spam_message)
    }
    MessageListActionConfirmationDialog(
        labels = MessageListActionConfirmationLabels(
            title = title,
            message = message,
            confirm = stringResource(Res.string.ut_confirm_delete_yes),
            cancel = stringResource(Res.string.ut_confirm_delete_no),
        ),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

/** Thunderbird's confirm-delete dialog for [count] messages. */
@Composable
internal fun DeleteConfirmationDialog(count: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val one = stringResource(Res.string.ut_confirm_delete_one)
    val many = stringResource(Res.string.ut_confirm_delete_many, count)
    MessageListDeleteConfirmationDialog(
        count = count,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        labels = MessageListDeleteConfirmationLabels(
            title = stringResource(Res.string.ut_confirm_delete_title),
            message = { if (it == 1) one else many },
            confirm = stringResource(Res.string.ut_confirm_delete_yes),
            cancel = stringResource(Res.string.ut_confirm_delete_no),
        ),
    )
}

/** The selection toolbar's labels, from the UT string resources. */
@Composable
internal fun selectionLabels(): MessageListSelectionLabels = MessageListSelectionLabels(
    markRead = stringResource(Res.string.ut_action_mark_read),
    markUnread = stringResource(Res.string.ut_action_mark_unread),
    star = stringResource(Res.string.ut_action_star),
    unstar = stringResource(Res.string.ut_action_remove_star),
    spam = stringResource(Res.string.ut_action_spam),
)

/** True when the delete or spam confirmation setting holds [event] until the user answers. */
internal fun holdsForConfirmation(event: MessageListEvent, preferences: MessageListPreferences?): Boolean =
    pendingDeleteConfirmation(event, preferences) != null || pendingSpamConfirmation(event, preferences) != null

/** The delete or spam dialog for an event held by its confirmation setting; [onDone] gets the user's answer. */
@Composable
internal fun HeldEventDialog(
    held: MessageListEvent?,
    preferences: MessageListPreferences?,
    onDone: (confirmed: Boolean) -> Unit,
) {
    val event = held ?: return
    val deleting = pendingDeleteConfirmation(event, preferences)
    val affected = deleting ?: pendingSpamConfirmation(event, preferences) ?: return
    val count = affected.sumOf { maxOf(it.threadCount, 1) }
    if (deleting != null) {
        DeleteConfirmationDialog(count, onConfirm = { onDone(true) }, onDismiss = { onDone(false) })
    } else {
        SpamConfirmationDialog(count, onConfirm = { onDone(true) }, onDismiss = { onDone(false) })
    }
}
