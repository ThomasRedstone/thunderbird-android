package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import net.thunderbird.app.ubuntutouch.MailMessageKey
import net.thunderbird.app.ubuntutouch.MailSelectionAction
import net.thunderbird.app.ubuntutouch.RefileKind
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_action_mark_read
import net.thunderbird.app.ubuntutouch.resources.ut_action_mark_unread
import net.thunderbird.app.ubuntutouch.resources.ut_action_remove_star
import net.thunderbird.app.ubuntutouch.resources.ut_action_star
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_delete_many
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_delete_no
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_delete_one
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_delete_title
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_delete_yes
import net.thunderbird.core.common.action.SwipeAction
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.mail.message.list.ui.MessageListContract
import net.thunderbird.feature.mail.message.list.ui.component.organism.MessageListSelectionBar
import net.thunderbird.feature.mail.message.list.ui.component.organism.MessageListSelectionLabels
import net.thunderbird.feature.mail.message.list.ui.component.organism.markAsReadTarget
import net.thunderbird.feature.mail.message.list.ui.component.organism.starTarget
import net.thunderbird.feature.mail.message.list.ui.component.rememberMessageListScope
import net.thunderbird.feature.mail.message.list.ui.confirmation.MessageListDeleteConfirmationDialog
import net.thunderbird.feature.mail.message.list.ui.confirmation.MessageListDeleteConfirmationLabels
import net.thunderbird.feature.mail.message.list.ui.confirmation.pendingDeleteConfirmation
import net.thunderbird.feature.mail.message.list.ui.event.MessageItemEvent
import net.thunderbird.feature.mail.message.list.ui.event.MessageListEvent
import net.thunderbird.feature.mail.message.list.ui.event.RefileEvent
import net.thunderbird.feature.mail.message.list.ui.state.MessageItemUi
import net.thunderbird.feature.mail.message.list.ui.state.MessageListState
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun CanonicalMessageListScreen(
    canonical: MessageListState,
    dispatchEvent: (MessageListEvent) -> Unit,
    renderer: MessageListContract.MessageListScreenRenderer,
    modifier: Modifier = Modifier,
    filings: CanonicalFilings = CanonicalFilings(),
    onChooseMove: (Boolean) -> Unit = {},
    onMoveTo: (String) -> Unit = {},
) {
    // Thunderbird's confirm-delete settings hold a delete (toolbar, list or swipe) until the user answers the dialog.
    var pendingDelete by remember { mutableStateOf<MessageListEvent?>(null) }
    val confirmedDispatch: (MessageListEvent) -> Unit = { event ->
        if (pendingDeleteConfirmation(event, canonical.preferences) !=
            null
        ) {
            pendingDelete = event
        } else {
            dispatchEvent(event)
        }
    }
    pendingDelete?.let { held ->
        val count = pendingDeleteConfirmation(held, canonical.preferences)?.sumOf { maxOf(it.threadCount, 1) }
        if (count != null) {
            val one = stringResource(Res.string.ut_confirm_delete_one)
            val many = stringResource(Res.string.ut_confirm_delete_many, count)
            MessageListDeleteConfirmationDialog(
                count = count,
                onConfirm = {
                    pendingDelete = null
                    dispatchEvent(held)
                },
                onDismiss = { pendingDelete = null },
                labels = MessageListDeleteConfirmationLabels(
                    title = stringResource(Res.string.ut_confirm_delete_title),
                    message = { if (it == 1) one else many },
                    confirm = stringResource(Res.string.ut_confirm_delete_yes),
                    cancel = stringResource(Res.string.ut_confirm_delete_no),
                ),
            )
        }
    }
    Column(modifier) {
        // Thunderbird's selection toolbar replaces the old Select/Cancel buttons while selecting. Delete, archive and
        // move are listed per folder: each files through the move journal where the account has the folder.
        (canonical as? MessageListState.SelectingMessages)?.let { selecting ->
            MessageListSelectionBar(
                state = selecting,
                dispatchEvent = confirmedDispatch,
                available = filings.actions(),
                onMove = { onChooseMove(true) },
                labels = MessageListSelectionLabels(
                    markRead = stringResource(Res.string.ut_action_mark_read),
                    markUnread = stringResource(Res.string.ut_action_mark_unread),
                    star = stringResource(Res.string.ut_action_star),
                    unstar = stringResource(Res.string.ut_action_remove_star),
                ),
            )
        }
        if (filings.picking) {
            MoveTargetPicker(filings.targets, onMoveTo, { onChooseMove(false) }, Modifier.weight(1f))
        } else {
            with(renderer) {
                rememberMessageListScope().Render(
                    state = canonical,
                    dispatchEvent = confirmedDispatch,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** A swipe that selects is the same event as a long press; the reducer and the mailbox then handle it alike. */
internal fun MessageListEvent.resolveSwipe(): MessageListEvent =
    if (this is MessageItemEvent.OnSwipeMessage && swipeAction == SwipeAction.ToggleSelection) {
        MessageItemEvent.ToggleSelectMessages(message)
    } else {
        this
    }

/** Keep cache writes in LiveMailViewModel, which owns the pending-action journal and reload. */
internal fun handleCanonicalMessageListEvent(
    event: MessageListEvent,
    mailbox: LiveMailState,
    dispatch: (LiveMailEvent) -> Unit,
) {
    if (mailbox.busy) return
    when (event) {
        is MessageItemEvent -> handleMessageItemEvent(event, mailbox, dispatch)
        MessageListEvent.ExitSelectionMode -> dispatch(LiveMailEvent.Selection(MailSelectionAction.Clear))
        MessageListEvent.EnterSelectionMode -> dispatch(LiveMailEvent.Selection(MailSelectionAction.Start))
        MessageListEvent.Refresh -> dispatch(LiveMailEvent.Refresh)
        is RefileEvent.DeleteMessages -> mailbox.file(event.messages, RefileKind.DELETE, null, dispatch)
        is RefileEvent.ArchiveMessages -> mailbox.file(event.messages, RefileKind.ARCHIVE, null, dispatch)
        else -> Unit
    }
}

private fun handleMessageItemEvent(
    event: MessageItemEvent,
    mailbox: LiveMailState,
    dispatch: (LiveMailEvent) -> Unit,
) {
    when (event) {
        is MessageItemEvent.OnMessageClick -> {
            val keys = mailbox.keysFor(event.message)
            val key = keys.firstOrNull() ?: return
            when {
                mailbox.selection.active -> mailbox.toggleSelection(listOf(event.message), dispatch)

                event.message.threadCount > 1 -> mailbox.threadRootOf(event.message)?.let {
                    dispatch(LiveMailEvent.OpenThread(it))
                }

                else -> dispatch(LiveMailEvent.OpenMessage(key.uid))
            }
        }

        is MessageItemEvent.ToggleSelectMessages -> mailbox.toggleSelection(event.messages, dispatch)

        is MessageItemEvent.ToggleFavourite ->
            mailbox.queueFlag(event.messages, Flag.FLAGGED, event.messages.starTarget(), dispatch)

        is MessageItemEvent.ToggleReadUnread ->
            mailbox.queueFlag(event.messages, Flag.SEEN, event.messages.markAsReadTarget(), dispatch)

        is MessageItemEvent.OnSwipeMessage -> mailbox.swipe(event.message, event.swipeAction, dispatch)

        MessageItemEvent.SelectAll -> {
            if (!mailbox.selection.active) dispatch(LiveMailEvent.Selection(MailSelectionAction.Start))
            dispatch(LiveMailEvent.Selection(MailSelectionAction.All))
        }

        MessageItemEvent.DeselectAll -> dispatch(LiveMailEvent.Selection(MailSelectionAction.Clear))

        else -> Unit
    }
}

/** Swipe actions UT offers (see [utSwipeActions]); selection toggles arrive already rewritten by [resolveSwipe]. */
private fun LiveMailState.swipe(message: MessageItemUi, action: SwipeAction, dispatch: (LiveMailEvent) -> Unit) {
    when (action) {
        SwipeAction.ToggleRead -> queueFlag(listOf(message), Flag.SEEN, listOf(message).markAsReadTarget(), dispatch)
        SwipeAction.ToggleStar -> queueFlag(listOf(message), Flag.FLAGGED, listOf(message).starTarget(), dispatch)
        SwipeAction.Delete -> file(listOf(message), RefileKind.DELETE, null, dispatch)
        SwipeAction.Archive -> file(listOf(message), RefileKind.ARCHIVE, null, dispatch)
        SwipeAction.Move -> chooseMoveFor(message, dispatch)
        else -> Unit
    }
}

internal fun LiveMailState.keyFor(message: MessageItemUi): MailMessageKey? {
    val key = account?.let { owner -> folder?.let { MailMessageKey(owner, it.id, message.messageReference) } }
        ?: return null
    return key.takeIf { message.account.id == it.account && messages.any { row -> row.id == it.uid } }
}

/**
 * A flag change on [messages] for the journal: a row action selects its message first, a toolbar action applies to the
 * selection the mailbox already mirrors.
 */
private fun LiveMailState.queueFlag(
    messages: List<MessageItemUi>,
    flag: Flag,
    enabled: Boolean,
    dispatch: (LiveMailEvent) -> Unit,
) {
    selectForRowAction(messages, dispatch) ?: return
    dispatch(LiveMailEvent.Selection(MailSelectionAction.ApplyFlag(flag, enabled)))
}

/**
 * A filing of [messages] for the journal: a row action selects its message first, a toolbar action applies to the
 * selection the mailbox already mirrors. Whether Trash, Archive or the target exists is decided by the mailbox state.
 */
private fun LiveMailState.file(
    messages: List<MessageItemUi>,
    kind: RefileKind,
    target: String?,
    dispatch: (LiveMailEvent) -> Unit,
) {
    // Nothing is selected for a filing the open folder does not offer (no Trash or Archive, or already inside it).
    val open = folder?.id
    val destination = when (kind) {
        RefileKind.DELETE -> trashFolder
        RefileKind.ARCHIVE -> archiveFolder
        RefileKind.MOVE -> target
    }
    if (destination == null || destination == open) return
    selectForRowAction(messages, dispatch) ?: return
    dispatch(LiveMailEvent.Selection(MailSelectionAction.Refile(kind, target)))
}

/** A move swipe selects its row and opens the folder picker; the choice then files the selection. */
private fun LiveMailState.chooseMoveFor(message: MessageItemUi, dispatch: (LiveMailEvent) -> Unit) {
    if (folders.none { it.id != folder?.id }) return
    selectForRowAction(listOf(message), dispatch) ?: return
    dispatch(LiveMailEvent.Selection(MailSelectionAction.ChooseMove(true)))
}

/** Selects [messages] when nothing is being selected; returns their keys, or null when the action must not run. */
private fun LiveMailState.selectForRowAction(
    messages: List<MessageItemUi>,
    dispatch: (LiveMailEvent) -> Unit,
): Set<MailMessageKey>? {
    val perMessage = messages.map(::keysFor)
    val wanted = perMessage.flatten().toSet()
    // While selecting, only the toolbar acts, on exactly the selection; a tap on one row is not a bulk action.
    val allowed = wanted.isNotEmpty() && perMessage.none { it.isEmpty() } &&
        (!selection.active || selection.keys == wanted)
    if (allowed && !selection.active) {
        dispatch(LiveMailEvent.Selection(MailSelectionAction.Start))
        wanted.forEach { key -> dispatch(LiveMailEvent.Selection(MailSelectionAction.Toggle(key))) }
    }
    return wanted.takeIf { allowed }
}
