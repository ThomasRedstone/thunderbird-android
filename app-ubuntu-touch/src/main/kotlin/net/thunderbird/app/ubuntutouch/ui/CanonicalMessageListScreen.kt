package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.thunderbird.app.ubuntutouch.MailMessageKey
import net.thunderbird.app.ubuntutouch.MailSelectionAction
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_action_mark_read
import net.thunderbird.app.ubuntutouch.resources.ut_action_mark_unread
import net.thunderbird.app.ubuntutouch.resources.ut_action_remove_star
import net.thunderbird.app.ubuntutouch.resources.ut_action_star
import net.thunderbird.core.common.action.SwipeAction
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.mail.message.list.ui.MessageListContract
import net.thunderbird.feature.mail.message.list.ui.component.organism.MessageListSelectionBar
import net.thunderbird.feature.mail.message.list.ui.component.organism.MessageListSelectionLabels
import net.thunderbird.feature.mail.message.list.ui.component.organism.markAsReadTarget
import net.thunderbird.feature.mail.message.list.ui.component.organism.starTarget
import net.thunderbird.feature.mail.message.list.ui.component.rememberMessageListScope
import net.thunderbird.feature.mail.message.list.ui.event.MessageItemEvent
import net.thunderbird.feature.mail.message.list.ui.event.MessageListEvent
import net.thunderbird.feature.mail.message.list.ui.state.MessageItemUi
import net.thunderbird.feature.mail.message.list.ui.state.MessageListState
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun CanonicalMessageListScreen(
    canonical: MessageListState,
    dispatchEvent: (MessageListEvent) -> Unit,
    renderer: MessageListContract.MessageListScreenRenderer,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        // Thunderbird's selection toolbar replaces the old Select/Cancel buttons while selecting. Delete and archive
        // stay hidden: the pending-action journal only records flag changes.
        (canonical as? MessageListState.SelectingMessages)?.let { selecting ->
            MessageListSelectionBar(
                state = selecting,
                dispatchEvent = dispatchEvent,
                labels = MessageListSelectionLabels(
                    markRead = stringResource(Res.string.ut_action_mark_read),
                    markUnread = stringResource(Res.string.ut_action_mark_unread),
                    star = stringResource(Res.string.ut_action_star),
                    unstar = stringResource(Res.string.ut_action_remove_star),
                ),
            )
        }
        with(renderer) {
            rememberMessageListScope().Render(
                state = canonical,
                dispatchEvent = dispatchEvent,
                modifier = Modifier.weight(1f),
            )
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
            val key = mailbox.keyFor(event.message) ?: return
            if (mailbox.selection.active) {
                dispatch(LiveMailEvent.Selection(MailSelectionAction.Toggle(key)))
            } else {
                dispatch(LiveMailEvent.OpenMessage(key.uid))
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
        else -> Unit
    }
}

private fun LiveMailState.toggleSelection(messages: List<MessageItemUi>, dispatch: (LiveMailEvent) -> Unit) {
    val keys = messages.mapNotNull(::keyFor)
    if (keys.isNotEmpty()) {
        if (!selection.active) dispatch(LiveMailEvent.Selection(MailSelectionAction.Start))
        keys.forEach { key -> dispatch(LiveMailEvent.Selection(MailSelectionAction.Toggle(key))) }
    }
}

private fun LiveMailState.keyFor(message: MessageItemUi): MailMessageKey? {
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
    val wanted = messages.mapNotNull(::keyFor).toSet()
    if (wanted.isEmpty() || wanted.size != messages.size) return
    // While selecting, only the toolbar acts, on exactly the selection; a tap on one row is not a bulk action.
    if (selection.active && selection.keys != wanted) return
    if (!selection.active) {
        dispatch(LiveMailEvent.Selection(MailSelectionAction.Start))
        wanted.forEach { key -> dispatch(LiveMailEvent.Selection(MailSelectionAction.Toggle(key))) }
    }
    dispatch(LiveMailEvent.Selection(MailSelectionAction.ApplyFlag(flag, enabled)))
}
