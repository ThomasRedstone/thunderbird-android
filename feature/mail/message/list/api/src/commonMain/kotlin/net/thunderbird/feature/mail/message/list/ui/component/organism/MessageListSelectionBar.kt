package net.thunderbird.feature.mail.message.list.ui.component.organism

import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentSetOf
import net.thunderbird.components.ui.bolt.atom.button.ButtonIcon
import net.thunderbird.components.ui.bolt.atom.icon.Icons
import net.thunderbird.components.ui.bolt.organism.TopAppBar
import net.thunderbird.feature.mail.message.list.ui.event.MessageItemEvent
import net.thunderbird.feature.mail.message.list.ui.event.MessageListEvent
import net.thunderbird.feature.mail.message.list.ui.event.RefileEvent
import net.thunderbird.feature.mail.message.list.ui.state.MessageItemUi
import net.thunderbird.feature.mail.message.list.ui.state.MessageListState

const val MESSAGE_LIST_SELECTION_BAR_TEST_TAG = "MessageListSelectionBar"
const val MESSAGE_LIST_SELECTION_EXIT_TEST_TAG = "MessageListSelectionBar_Exit"
const val MESSAGE_LIST_SELECTION_ALL_TEST_TAG = "MessageListSelectionBar_SelectAll"
const val MESSAGE_LIST_SELECTION_READ_TEST_TAG = "MessageListSelectionBar_ReadUnread"
const val MESSAGE_LIST_SELECTION_STAR_TEST_TAG = "MessageListSelectionBar_Star"
const val MESSAGE_LIST_SELECTION_DELETE_TEST_TAG = "MessageListSelectionBar_Delete"
const val MESSAGE_LIST_SELECTION_ARCHIVE_TEST_TAG = "MessageListSelectionBar_Archive"
const val MESSAGE_LIST_SELECTION_MOVE_TEST_TAG = "MessageListSelectionBar_Move"
const val MESSAGE_LIST_SELECTION_SPAM_TEST_TAG = "MessageListSelectionBar_Spam"

/** Bulk actions of Thunderbird's message selection toolbar that a host may offer beyond read/unread and star. */
enum class MessageListSelectionAction { Delete, Archive, Move, Spam }

/** Accessible text for the selection bar; hosts pass their localised strings. */
data class MessageListSelectionLabels(
    val exit: String = "Cancel selection",
    val selectAll: String = "Select all",
    val markRead: String = "Mark as read",
    val markUnread: String = "Mark as unread",
    val star: String = "Add star",
    val unstar: String = "Remove star",
    val delete: String = "Delete",
    val archive: String = "Archive",
    val move: String = "Move",
    val spam: String = "Spam",
    val selected: (Int) -> String = { count -> "$count selected" },
)

/** The messages currently selected, in list order. */
fun MessageListState.SelectingMessages.selectedMessages(): List<MessageItemUi> = messages.filter { it.selected }

/** As in Thunderbird's action mode: when any selected message is unread the action marks all read, else unread. */
fun List<MessageItemUi>.markAsReadTarget(): Boolean = any { it.state != MessageItemUi.State.Read }

/** When any selected message is not starred the action stars all, else removes the star from all. */
fun List<MessageItemUi>.starTarget(): Boolean = any { !it.starred }

/**
 * The event a bulk [action] produces for [selected], or `null` when nothing is selected. Move has no event of its own:
 * it needs a destination folder, which the host asks for (see `onMove` of [MessageListSelectionBar]).
 * Read/unread and star are toggles in the shared event model, so the host resolves the direction with
 * [markAsReadTarget] and [starTarget] against the same list.
 */
fun selectionActionEvent(action: MessageListSelectionAction, selected: List<MessageItemUi>): MessageListEvent? =
    if (selected.isEmpty()) {
        null
    } else {
        when (action) {
            MessageListSelectionAction.Delete -> RefileEvent.DeleteMessages(selected)
            MessageListSelectionAction.Archive -> RefileEvent.ArchiveMessages(selected)
            MessageListSelectionAction.Spam -> RefileEvent.SpamMessages(selected)
            MessageListSelectionAction.Move -> null
        }
    }

/**
 * Thunderbird's selection toolbar for the shared message list: count, leave selection, select all, read/unread,
 * star and, where [available], delete, archive and move. Move calls [onMove] so the host can ask for a folder.
 */
@Composable
fun MessageListSelectionBar(
    state: MessageListState.SelectingMessages,
    dispatchEvent: (MessageListEvent) -> Unit,
    modifier: Modifier = Modifier,
    labels: MessageListSelectionLabels = MessageListSelectionLabels(),
    available: ImmutableSet<MessageListSelectionAction> = persistentSetOf(),
    onMove: () -> Unit = {},
) {
    val selected = state.selectedMessages()
    val markRead = selected.markAsReadTarget()
    val star = selected.starTarget()
    TopAppBar(
        title = labels.selected(selected.size),
        modifier = modifier.testTag(MESSAGE_LIST_SELECTION_BAR_TEST_TAG),
        navigationIcon = {
            ButtonIcon(
                onClick = { dispatchEvent(MessageListEvent.ExitSelectionMode) },
                imageVector = Icons.Outlined.Close,
                contentDescription = labels.exit,
                modifier = Modifier.testTag(MESSAGE_LIST_SELECTION_EXIT_TEST_TAG),
            )
        },
        actions = {
            ButtonIcon(
                onClick = { dispatchEvent(MessageItemEvent.SelectAll) },
                imageVector = Icons.Outlined.CheckCircle,
                contentDescription = labels.selectAll,
                modifier = Modifier.testTag(MESSAGE_LIST_SELECTION_ALL_TEST_TAG),
            )
            ButtonIcon(
                onClick = { dispatchEvent(MessageItemEvent.ToggleReadUnread(selected)) },
                imageVector = if (markRead) Icons.Outlined.MarkEmailRead else Icons.Outlined.MarkEmailUnread,
                contentDescription = if (markRead) labels.markRead else labels.markUnread,
                enabled = selected.isNotEmpty(),
                modifier = Modifier.testTag(MESSAGE_LIST_SELECTION_READ_TEST_TAG),
            )
            ButtonIcon(
                onClick = { dispatchEvent(MessageItemEvent.ToggleFavourite(selected)) },
                imageVector = if (star) Icons.Outlined.Star else Icons.Filled.Star,
                contentDescription = if (star) labels.star else labels.unstar,
                enabled = selected.isNotEmpty(),
                modifier = Modifier.testTag(MESSAGE_LIST_SELECTION_STAR_TEST_TAG),
            )
            FilingButtons(
                available = available,
                hasSelection = selected.isNotEmpty(),
                labels = labels,
                onFile = { dispatchSelection(it, selected, dispatchEvent) },
                onMove = onMove,
            )
        },
    )
}

@Composable
private fun FilingButtons(
    available: ImmutableSet<MessageListSelectionAction>,
    hasSelection: Boolean,
    labels: MessageListSelectionLabels,
    onFile: (MessageListSelectionAction) -> Unit,
    onMove: () -> Unit,
) {
    Row {
        if (MessageListSelectionAction.Move in available) {
            ButtonIcon(
                onClick = onMove,
                imageVector = Icons.Outlined.DriveFileMove,
                contentDescription = labels.move,
                enabled = hasSelection,
                modifier = Modifier.testTag(MESSAGE_LIST_SELECTION_MOVE_TEST_TAG),
            )
        }
        if (MessageListSelectionAction.Archive in available) {
            ButtonIcon(
                onClick = { onFile(MessageListSelectionAction.Archive) },
                imageVector = Icons.Outlined.Archive,
                contentDescription = labels.archive,
                enabled = hasSelection,
                modifier = Modifier.testTag(MESSAGE_LIST_SELECTION_ARCHIVE_TEST_TAG),
            )
        }
        if (MessageListSelectionAction.Spam in available) {
            ButtonIcon(
                onClick = { onFile(MessageListSelectionAction.Spam) },
                imageVector = Icons.Outlined.Report,
                contentDescription = labels.spam,
                enabled = hasSelection,
                modifier = Modifier.testTag(MESSAGE_LIST_SELECTION_SPAM_TEST_TAG),
            )
        }
        if (MessageListSelectionAction.Delete in available) {
            ButtonIcon(
                onClick = { onFile(MessageListSelectionAction.Delete) },
                imageVector = Icons.Outlined.Delete,
                contentDescription = labels.delete,
                enabled = hasSelection,
                modifier = Modifier.testTag(MESSAGE_LIST_SELECTION_DELETE_TEST_TAG),
            )
        }
    }
}

private fun dispatchSelection(
    action: MessageListSelectionAction,
    selected: List<MessageItemUi>,
    dispatchEvent: (MessageListEvent) -> Unit,
) {
    selectionActionEvent(action, selected)?.let(dispatchEvent)
}
