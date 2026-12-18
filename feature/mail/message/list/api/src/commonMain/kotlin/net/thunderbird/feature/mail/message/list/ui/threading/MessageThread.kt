package net.thunderbird.feature.mail.message.list.ui.threading

import net.thunderbird.feature.mail.message.list.ui.state.MessageItemUi

/**
 * One row of a threaded list: the [representative] message (the newest) stands for all [members], which are kept in
 * the order the list had them. A message without a thread is a thread of one.
 */
data class MessageThread<T>(val representative: T, val members: List<T>) {
    val count: Int get() = members.size
}

/**
 * Groups [this] list by thread as Thunderbird's threaded message list does: each thread becomes one row, shown
 * where its first message was in the incoming order, represented by its newest message ([isNewer] decides). Messages
 * with a `null` thread id (or `0`, which no stored thread uses) stay as rows of their own.
 */
fun <T> List<T>.groupedByThread(
    threadOf: (T) -> Long?,
    isNewer: (candidate: T, current: T) -> Boolean,
): List<MessageThread<T>> {
    val groups = LinkedHashMap<Any, MutableList<T>>()
    forEachIndexed { index, item ->
        val thread = threadOf(item)?.takeIf { it != 0L }
        groups.getOrPut(if (thread == null) SingleKey(index) else ThreadKey(thread)) { mutableListOf() }.add(item)
    }
    return groups.values.map { group ->
        MessageThread(group.reduce { newest, next -> if (isNewer(next, newest)) next else newest }, group)
    }
}

private data class ThreadKey(val id: Long)
private data class SingleKey(val index: Int)

/**
 * The list row of a thread built from its [representative] row and the rows of all [members]: as in Thunderbird's
 * thread aggregation it is unread while any member is, starred while any member is, and carries the member count.
 */
fun threadRow(representative: MessageItemUi, members: List<MessageItemUi>): MessageItemUi {
    if (members.size < 2) return representative
    return representative.copy(
        state = if (members.any { it.state != MessageItemUi.State.Read }) {
            MessageItemUi.State.Unread
        } else {
            MessageItemUi.State.Read
        },
        starred = members.any { it.starred },
        hasAttachments = members.any { it.hasAttachments },
        answered = members.all { it.answered },
        forwarded = members.all { it.forwarded },
        selected = members.all { it.selected },
        threadCount = members.size,
    )
}
