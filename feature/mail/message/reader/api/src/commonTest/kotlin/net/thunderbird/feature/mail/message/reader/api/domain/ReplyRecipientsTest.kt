package net.thunderbird.feature.mail.message.reader.api.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReplyRecipientsTest {
    private val isMe = { address: String -> address == "me" }
    private val anyIsMe = { addresses: List<String> -> addresses.any(isMe) }

    @Test
    fun `reply goes to Reply-To, then list post, then From`() {
        assertEquals(listOf("r"), replyToRecipients(listOf("r"), listOf("l"), listOf("f"), emptyList(), anyIsMe))
        assertEquals(listOf("l"), replyToRecipients(emptyList(), listOf("l"), listOf("f"), emptyList(), anyIsMe))
        assertEquals(listOf("f"), replyToRecipients(emptyList(), emptyList(), listOf("f"), emptyList(), anyIsMe))
    }

    @Test
    fun `reply to own message goes to the original recipients`() {
        val result = replyToRecipients(emptyList(), emptyList(), listOf("me"), listOf("a", "b"), anyIsMe)

        assertEquals(listOf("a", "b"), result)
    }

    @Test
    fun `reply all drops the user and duplicates`() {
        val result = replyAllRecipients(
            replyTo = emptyList(),
            listPost = emptyList(),
            from = listOf("f"),
            to = listOf("me", "a", "f"),
            cc = listOf("a", "c", "me"),
            anyIsIdentity = anyIsMe,
            isIdentity = isMe,
        )

        assertEquals(listOf("f", "a"), result.to)
        assertEquals(listOf("c"), result.cc)
    }

    @Test
    fun `one recipient only offers reply, none offers nothing`() {
        assertEquals(ReplyActions(ReplyAction.REPLY), replyActionsFor(1, 1, 0))
        assertNull(replyActionsFor(0, 0, 0).defaultAction)
    }

    @Test
    fun `several recipients also offer reply all`() {
        val actions = replyActionsFor(1, 1, 1)

        assertEquals(ReplyAction.REPLY, actions.defaultAction)
        assertEquals(listOf(ReplyAction.REPLY_ALL), actions.additionalActions)
        assertEquals(MessageReaderAction.ReplyAll, ReplyAction.REPLY_ALL.toMessageReaderAction())
    }
}
