package net.thunderbird.feature.mail.message.composer.response

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import com.fsck.k9.mail.Message
import com.fsck.k9.mail.internet.MimeMessage
import kotlin.test.Test

class ReplyThreadingTest {
    private fun message(id: String?, refs: Array<String>?): Message = object : MimeMessage() {
        override fun getMessageId(): String? = id

        override fun getReferences(): Array<String>? = refs
    }

    @Test
    fun replyWithoutReferencesReferencesOnlyTheParent() =
        assertThat(ReplyThreading.forReply(message("<a@x>", null))).isEqualTo(ReplyThreading("<a@x>", "<a@x>"))

    @Test
    fun replyAppendsTheParentToExistingReferences() {
        val reply = ReplyThreading.forReply(message("<c@x>", arrayOf("<a@x>", "<b@x>")))

        assertThat(reply).isEqualTo(ReplyThreading("<c@x>", "<a@x><b@x> <c@x>"))
    }

    @Test
    fun forwardReferencesOnlyTheForwardedMessage() {
        val forward = ReplyThreading.forForward(message("<c@x>", arrayOf("<a@x>")))

        assertThat(forward).isEqualTo(ReplyThreading("<c@x>", "<c@x>"))
    }

    @Test
    fun missingOrEmptyMessageIdGivesNoThreading() {
        assertThat(ReplyThreading.forReply(message(null, null))).isNull()
        assertThat(ReplyThreading.forForward(message("", null))).isNull()
    }
}
