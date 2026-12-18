package net.thunderbird.app.ubuntutouch.ui

import net.thunderbird.app.ubuntutouch.MailMessageKey
import net.thunderbird.app.ubuntutouch.MailSelectionAction
import net.thunderbird.feature.mail.message.list.ui.state.MessageItemUi

/** A thread row stands for every message of its conversation: all selected deselects them, otherwise it fills in. */
internal fun LiveMailState.toggleSelection(messages: List<MessageItemUi>, dispatch: (LiveMailEvent) -> Unit) {
    val keys = messages.flatMap(::keysFor).distinct()
    if (keys.isNotEmpty()) {
        if (!selection.active) dispatch(LiveMailEvent.Selection(MailSelectionAction.Start))
        val flip = if (keys.all { it in selection.keys }) keys else keys.filter { it !in selection.keys }
        flip.forEach { key -> dispatch(LiveMailEvent.Selection(MailSelectionAction.Toggle(key))) }
    }
}

/** The thread root a grouped row opens: the conversation of the message the row shows. */
internal fun LiveMailState.threadRootOf(message: MessageItemUi): Long? =
    messages.firstOrNull { it.id == message.messageReference }?.threadRoot?.takeIf { it != 0L }

/** The mailbox messages a row acts on: itself, or every message of its conversation for a thread row. */
internal fun LiveMailState.keysFor(message: MessageItemUi): List<MailMessageKey> {
    val key = keyFor(message) ?: return emptyList()
    val root = if (message.threadCount > 1) threadRootOf(message) else null
    return if (root == null) listOf(key) else messages.filter { it.threadRoot == root }.map { key.copy(uid = it.id) }
}
