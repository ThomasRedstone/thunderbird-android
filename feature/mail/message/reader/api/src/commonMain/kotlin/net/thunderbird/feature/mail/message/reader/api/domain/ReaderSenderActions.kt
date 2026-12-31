package net.thunderbird.feature.mail.message.reader.api.domain

/**
 * The entries of Thunderbird's `single_message_options` popup, opened from the ⋮ in the header's sender row, that
 * this port can carry out. Thunderbird also offers "Forward as attachment" and "Share" there; neither exists here yet.
 */
enum class ReaderSenderMenuEntry {
    REPLY,
    REPLY_ALL,
    FORWARD,
    EDIT_AS_NEW,
}

/**
 * The sender row's actions: [primary] is the reply icon beside the ⋮ (none when there is nothing to reply to) and
 * [popup] is what the ⋮ opens, in Thunderbird's order (no ⋮ when it is empty).
 */
data class ReaderSenderActions(
    val primary: ReplyAction? = null,
    val popup: List<ReaderSenderMenuEntry> = emptyList(),
)

/**
 * By the rules of Thunderbird's `MessageHeader`: the reply icon is the [ReplyActions.defaultAction], and the popup
 * keeps Reply and Reply all only when they are among the [ReplyActions.additionalActions]. [replyActions] null (the
 * host has not worked them out) makes Reply the icon and keeps Reply all in the popup, so both stay reachable.
 * Replying and forwarding need [canRespond]; "Edit as new message" needs [canEditAsNew].
 */
fun readerSenderActions(
    replyActions: ReplyActions?,
    canRespond: Boolean,
    canEditAsNew: Boolean,
): ReaderSenderActions {
    val actions = replyActions ?: ReplyActions(ReplyAction.REPLY, listOf(ReplyAction.REPLY_ALL))
    if (!canRespond) {
        return ReaderSenderActions(popup = listOfNotNull(ReaderSenderMenuEntry.EDIT_AS_NEW.takeIf { canEditAsNew }))
    }
    val popup = buildList {
        if (ReplyAction.REPLY in actions.additionalActions) add(ReaderSenderMenuEntry.REPLY)
        if (ReplyAction.REPLY_ALL in actions.additionalActions) add(ReaderSenderMenuEntry.REPLY_ALL)
        add(ReaderSenderMenuEntry.FORWARD)
        if (canEditAsNew) add(ReaderSenderMenuEntry.EDIT_AS_NEW)
    }
    return ReaderSenderActions(actions.defaultAction, popup)
}
