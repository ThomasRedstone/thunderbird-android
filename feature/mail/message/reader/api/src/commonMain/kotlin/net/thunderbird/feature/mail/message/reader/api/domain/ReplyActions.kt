package net.thunderbird.feature.mail.message.reader.api.domain

data class ReplyActions(
    val defaultAction: ReplyAction?,
    val additionalActions: List<ReplyAction> = emptyList(),
)

enum class ReplyAction {
    REPLY,
    REPLY_ALL,
}

/**
 * The actions the reader offers for one message. Reply and Forward need a complete plain-text body to quote;
 * [replyActions] null offers both replies; paging is offered only where the host has a neighbouring message.
 */
fun availableReaderActions(
    replyActions: ReplyActions?,
    canRespond: Boolean,
    starred: Boolean,
    previousAvailable: Boolean,
    nextAvailable: Boolean,
    busy: Boolean,
): Set<MessageReaderAction> = buildSet {
    if (canRespond) {
        val offered = replyActions?.let { listOfNotNull(it.defaultAction) + it.additionalActions }
        listOf(MessageReaderAction.Reply, MessageReaderAction.ReplyAll).forEach { action ->
            if (offered == null || offered.any { it.toMessageReaderAction() == action }) add(action)
        }
        add(MessageReaderAction.Forward)
    }
    if (!busy) {
        add(if (starred) MessageReaderAction.Unstar else MessageReaderAction.Star)
        if (previousAvailable) add(MessageReaderAction.Previous)
        if (nextAvailable) add(MessageReaderAction.Next)
    }
}
