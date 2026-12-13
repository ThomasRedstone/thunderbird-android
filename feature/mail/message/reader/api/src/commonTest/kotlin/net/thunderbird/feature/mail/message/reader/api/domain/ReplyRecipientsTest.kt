package net.thunderbird.feature.mail.message.reader.api.domain

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlin.test.Test

class ReplyRecipientsTest {
    @Test
    fun `one recipient only offers reply, none offers nothing`() {
        assertThat(replyActionsFor(1, 1, 0)).isEqualTo(ReplyActions(ReplyAction.REPLY))
        assertThat(replyActionsFor(0, 0, 0).defaultAction).isNull()
    }

    @Test
    fun `several recipients also offer reply all`() {
        val actions = replyActionsFor(1, 1, 1)

        assertThat(actions.defaultAction).isEqualTo(ReplyAction.REPLY)
        assertThat(actions.additionalActions).isEqualTo(listOf(ReplyAction.REPLY_ALL))
        assertThat(ReplyAction.REPLY_ALL.toMessageReaderAction()).isEqualTo(MessageReaderAction.ReplyAll)
    }
}
