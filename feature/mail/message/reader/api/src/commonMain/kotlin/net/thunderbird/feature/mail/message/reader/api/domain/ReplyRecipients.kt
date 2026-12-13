package net.thunderbird.feature.mail.message.reader.api.domain

/** Which reply actions to offer, moved from the Android `LegacyReplyActionStrategy`. */
fun replyActionsFor(replyToCount: Int, replyAllToCount: Int, replyAllCcCount: Int): ReplyActions {
    return if (replyAllToCount + replyAllCcCount <= 1) {
        ReplyActions(defaultAction = if (replyToCount == 0) null else ReplyAction.REPLY)
    } else {
        ReplyActions(defaultAction = ReplyAction.REPLY, additionalActions = listOf(ReplyAction.REPLY_ALL))
    }
}

fun ReplyAction.toMessageReaderAction(): MessageReaderAction = when (this) {
    ReplyAction.REPLY -> MessageReaderAction.Reply
    ReplyAction.REPLY_ALL -> MessageReaderAction.ReplyAll
}
