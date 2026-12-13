package net.thunderbird.feature.mail.message.reader.api.domain

/** Who a reply goes to: primary recipients and copies. */
data class ReplyRecipients<out A>(val to: List<A>, val cc: List<A> = emptyList())

/**
 * Who "Reply" answers, moved from the Android `ReplyToParser`: Reply-To, else the mailing list's post address,
 * else From; if that is the user themselves (their own sent mail), the original To recipients instead.
 */
fun <A> replyToRecipients(
    replyTo: List<A>,
    listPost: List<A>,
    from: List<A>,
    to: List<A>,
    anyIsIdentity: (List<A>) -> Boolean,
): List<A> {
    val candidates = replyTo.ifEmpty { listPost.ifEmpty { from } }
    return if (anyIsIdentity(candidates)) to else candidates
}

/** Who "Reply all" answers, moved from the Android `ReplyToParser`: everyone except the user, without duplicates. */
fun <A> replyAllRecipients(
    replyTo: List<A>,
    listPost: List<A>,
    from: List<A>,
    to: List<A>,
    cc: List<A>,
    anyIsIdentity: (List<A>) -> Boolean,
    isIdentity: (A) -> Boolean,
): ReplyRecipients<A> {
    val primary = replyToRecipients(replyTo, listPost, from, to, anyIsIdentity)
    val seen = primary.toMutableSet()
    val toResult = primary.toMutableList()
    val ccResult = mutableListOf<A>()

    fun collect(addresses: List<A>, into: MutableList<A>) {
        for (address in addresses) {
            if (address !in seen && !isIdentity(address)) {
                into.add(address)
                seen.add(address)
            }
        }
    }
    collect(from, toResult)
    collect(to, toResult)
    collect(cc, ccResult)
    return ReplyRecipients(toResult, ccResult)
}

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
