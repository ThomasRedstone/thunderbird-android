package net.thunderbird.feature.mail.message.reader.api.domain

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlin.test.Test

class ReaderSenderActionsTest {
    @Test
    fun `without reply actions the row replies and the popup offers reply all and forward`() {
        val testSubject = readerSenderActions(replyActions = null, canRespond = true, canEditAsNew = false)

        assertThat(testSubject.primary).isEqualTo(ReplyAction.REPLY)
        assertThat(testSubject.popup).containsExactly(ReaderSenderMenuEntry.REPLY_ALL, ReaderSenderMenuEntry.FORWARD)
    }

    @Test
    fun `the default reply is the icon and the others are listed in Thunderbird's popup order`() {
        val testSubject = readerSenderActions(
            replyActions = ReplyActions(ReplyAction.REPLY_ALL, listOf(ReplyAction.REPLY)),
            canRespond = true,
            canEditAsNew = true,
        )

        assertThat(testSubject.primary).isEqualTo(ReplyAction.REPLY_ALL)
        assertThat(testSubject.popup).containsExactly(
            ReaderSenderMenuEntry.REPLY,
            ReaderSenderMenuEntry.FORWARD,
            ReaderSenderMenuEntry.EDIT_AS_NEW,
        )
    }

    @Test
    fun `a message that cannot be answered keeps only edit as new`() {
        val testSubject = readerSenderActions(replyActions = null, canRespond = false, canEditAsNew = true)

        assertThat(testSubject.primary).isNull()
        assertThat(testSubject.popup).containsExactly(ReaderSenderMenuEntry.EDIT_AS_NEW)
    }
}
