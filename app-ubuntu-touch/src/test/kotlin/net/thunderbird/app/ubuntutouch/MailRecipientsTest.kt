package net.thunderbird.app.ubuntutouch

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import java.util.Locale
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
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

    @Test
    fun `date is absent without a sent date`() {
        assertNull(content(MailRecipients()).readerDate())
    }

    @Test
    fun `date within the past week shows the weekday`() {
        val sent = Instant.parse("2026-12-12T10:00:00Z").toEpochMilliseconds()
        val dated = MailContent(summary.copy(effectiveDate = sent), "Body", true)

        val text = dated.readerDate(Instant.parse("2026-12-13T12:00:00Z"), TimeZone.UTC, Locale.ENGLISH)

        assertEquals("Sat", text)
    }

    @Test
    fun `expanded groups list each header`() {
        val groups = content(
            MailRecipients(to = listOf(ReaderAddress("me@example.org")), cc = listOf(ReaderAddress("a@example.org"))),
        ).readerRecipientGroups("me@example.org")

        assertEquals(listOf(listOf("me"), listOf("a@example.org")), groups.map { it.names })
    }

    @Test
    fun `reply all is offered only when others are addressed`() {
        val alice = ReaderAddress("alice@example.org")
        val me = ReaderAddress("me@example.org")
        val solo = content(MailRecipients(from = listOf(alice), to = listOf(me)))
        val group = content(MailRecipients(from = listOf(alice), to = listOf(me, ReaderAddress("bob@example.org"))))

        assertEquals(emptyList(), solo.readerReplyActions("me@example.org").additionalActions)
        assertEquals(2, group.readerReplyActions("me@example.org").let { 1 + it.additionalActions.size })
    }
}
