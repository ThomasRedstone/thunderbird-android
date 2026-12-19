package net.thunderbird.feature.mail.message.reader.api.domain

import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.doesNotContain
import kotlin.test.Test

class ReaderActionsTest {
    private fun actions(
        replyActions: ReplyActions? = null,
        canRespond: Boolean = true,
        previous: Boolean = false,
        next: Boolean = false,
        busy: Boolean = false,
    ) = availableReaderActions(replyActions, canRespond, previous, next, busy)

    @Test
    fun `offers replies and forward by default`() {
        assertThat(actions()).containsExactlyInAnyOrder(
            MessageReaderAction.Reply,
            MessageReaderAction.ReplyAll,
            MessageReaderAction.Forward,
        )
    }

    @Test
    fun `leaves the star to the reader menu`() {
        assertThat(actions(previous = true, next = true)).doesNotContain(MessageReaderAction.Star)
        assertThat(actions(previous = true, next = true)).doesNotContain(MessageReaderAction.Unstar)
    }

    @Test
    fun `offers paging only where a neighbour exists`() {
        assertThat(actions(previous = true)).containsExactlyInAnyOrder(
            MessageReaderAction.Reply,
            MessageReaderAction.ReplyAll,
            MessageReaderAction.Forward,
            MessageReaderAction.Previous,
        )
    }

    @Test
    fun `follows the reply rules`() {
        assertThat(actions(replyActions = ReplyActions(ReplyAction.REPLY), next = true)).containsExactlyInAnyOrder(
            MessageReaderAction.Reply,
            MessageReaderAction.Forward,
            MessageReaderAction.Next,
        )
    }

    @Test
    fun `offers no responses when it cannot respond and no paging when busy`() {
        assertThat(actions(canRespond = false, next = true)).containsExactlyInAnyOrder(MessageReaderAction.Next)
        assertThat(actions(busy = true, next = true)).containsExactlyInAnyOrder(
            MessageReaderAction.Reply,
            MessageReaderAction.ReplyAll,
            MessageReaderAction.Forward,
        )
    }
}
