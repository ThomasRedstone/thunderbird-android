package net.thunderbird.feature.mail.message.reader.api.domain

import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import kotlin.test.Test

class ReaderActionsTest {
    private fun actions(
        replyActions: ReplyActions? = null,
        canRespond: Boolean = true,
        starred: Boolean = false,
        previous: Boolean = false,
        next: Boolean = false,
        busy: Boolean = false,
    ) = availableReaderActions(replyActions, canRespond, starred, previous, next, busy)

    @Test
    fun `offers replies, forward and star by default`() {
        assertThat(actions()).containsExactlyInAnyOrder(
            MessageReaderAction.Reply,
            MessageReaderAction.ReplyAll,
            MessageReaderAction.Forward,
            MessageReaderAction.Star,
        )
    }

    @Test
    fun `offers unstar for a starred message and paging only where a neighbour exists`() {
        assertThat(actions(starred = true, previous = true)).containsExactlyInAnyOrder(
            MessageReaderAction.Reply,
            MessageReaderAction.ReplyAll,
            MessageReaderAction.Forward,
            MessageReaderAction.Unstar,
            MessageReaderAction.Previous,
        )
    }

    @Test
    fun `follows the reply rules`() {
        assertThat(actions(replyActions = ReplyActions(ReplyAction.REPLY), next = true)).containsExactlyInAnyOrder(
            MessageReaderAction.Reply,
            MessageReaderAction.Forward,
            MessageReaderAction.Star,
            MessageReaderAction.Next,
        )
    }

    @Test
    fun `offers neither responses nor flags when it cannot respond or is busy`() {
        assertThat(actions(canRespond = false, next = true)).containsExactlyInAnyOrder(
            MessageReaderAction.Star,
            MessageReaderAction.Next,
        )
        assertThat(actions(busy = true, next = true)).containsExactlyInAnyOrder(
            MessageReaderAction.Reply,
            MessageReaderAction.ReplyAll,
            MessageReaderAction.Forward,
        )
    }
}
