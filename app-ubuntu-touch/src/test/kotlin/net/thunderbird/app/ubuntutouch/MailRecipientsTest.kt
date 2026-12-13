package net.thunderbird.app.ubuntutouch

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderAddress

class MailRecipientsTest {
    private val summary = MailSummary("1", "Subject", "Raw Sender <raw@example.org>", false)

    private fun content(recipients: MailRecipients) = MailContent(summary, "Body", true, recipients = recipients)

    @Test
    fun `sender uses the parsed From display name`() {
        val content = content(MailRecipients(from = listOf(ReaderAddress("alice@example.org", "Alice"))))

        assertEquals("Alice", content.readerSender())
    }

    @Test
    fun `sender falls back to the list text without a parsed From`() {
        assertEquals("Raw Sender <raw@example.org>", content(MailRecipients()).readerSender())
    }

    @Test
    fun `recipient line names the account identity as me`() {
        val content = content(
            MailRecipients(
                to = listOf(ReaderAddress("bob@example.org", "Bob"), ReaderAddress("ME@example.org")),
                cc = listOf(ReaderAddress("carol@example.org")),
            ),
        )

        assertEquals("me, Bob, carol@example.org", content.readerRecipients("me@example.org"))
    }

    @Test
    fun `recipient line is absent without recipients`() {
        assertNull(content(MailRecipients()).readerRecipients("me@example.org"))
    }
}
