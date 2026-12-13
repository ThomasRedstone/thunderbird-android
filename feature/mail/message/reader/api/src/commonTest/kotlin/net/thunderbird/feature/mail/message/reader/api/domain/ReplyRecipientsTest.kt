package net.thunderbird.feature.mail.message.reader.api.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReplyRecipientsTest {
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
