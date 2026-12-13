package net.thunderbird.feature.mail.message.composer.response

import com.fsck.k9.mail.Message
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

class ReplyThreadingTest {
    private fun message(id: String?, refs: Array<String>?) = mock<Message> {
        on { messageId } doReturn id
        on { references } doReturn refs
    }

    @Test
    fun replyWithoutReferencesReferencesOnlyTheParent() =
        assertEquals(ReplyThreading("<a@x>", "<a@x>"), ReplyThreading.forReply(message("<a@x>", null)))

    @Test
    fun replyAppendsTheParentToExistingReferences() = assertEquals(
        ReplyThreading("<c@x>", "<a@x><b@x> <c@x>"),
        ReplyThreading.forReply(message("<c@x>", arrayOf("<a@x>", "<b@x>"))),
    )

    @Test
    fun forwardReferencesOnlyTheForwardedMessage() =
        assertEquals(
            ReplyThreading("<c@x>", "<c@x>"),
            ReplyThreading.forForward(message("<c@x>", arrayOf("<a@x>"))),
        )

    @Test
    fun missingOrEmptyMessageIdGivesNoThreading() {
        assertNull(ReplyThreading.forReply(message(null, null)))
        assertNull(ReplyThreading.forForward(message("", null)))
    }
}
