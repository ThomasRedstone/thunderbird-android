package net.thunderbird.app.ubuntutouch

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import java.util.Locale
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderAddress

class MailRecipientsTest {
    private val summary = MailSummary("1", "Subject", "Raw Sender <raw@example.org>", false)

    private fun content(recipients: MailRecipients) = MailContent(summary, "Body", true, recipients = recipients)

    @Test
    fun `sender uses the parsed From display name`() {
        val content = content(MailRecipients(from = listOf(ReaderAddress("alice@example.org", "Alice"))))

        assertThat(content.readerSender()).isEqualTo("Alice")
    }

    @Test
    fun `sender falls back to the list text without a parsed From`() {
        assertThat(content(MailRecipients()).readerSender()).isEqualTo("Raw Sender <raw@example.org>")
    }

    @Test
    fun `recipient line names the account identity as me`() {
        val content = content(
            MailRecipients(
                to = listOf(ReaderAddress("bob@example.org", "Bob"), ReaderAddress("ME@example.org")),
                cc = listOf(ReaderAddress("carol@example.org")),
            ),
        )

        assertThat(content.readerRecipients("me@example.org")).isEqualTo("me, Bob, carol@example.org")
    }

    @Test
    fun `recipient line is absent without recipients`() {
        assertThat(content(MailRecipients()).readerRecipients("me@example.org")).isNull()
    }

    @Test
    fun `date is absent without a sent date`() {
        assertThat(content(MailRecipients()).readerDate()).isNull()
    }

    @Test
    fun `date within the past week shows the weekday`() {
        val sent = Instant.parse("2026-12-12T10:00:00Z").toEpochMilliseconds()
        val dated = MailContent(summary.copy(effectiveDate = sent), "Body", true)

        val text = dated.readerDate(Instant.parse("2026-12-13T12:00:00Z"), TimeZone.UTC, Locale.ENGLISH)

        assertThat(text).isEqualTo("Sat")
    }

    @Test
    fun `header date follows the locale like the list, never a US date for a UK user`() {
        val now = Instant.parse("2026-12-13T12:00:00Z")
        fun at(iso: String, locale: Locale) = MailContent(
            summary.copy(effectiveDate = Instant.parse(iso).toEpochMilliseconds()),
            "Body",
            true,
        ).readerDate(now, TimeZone.UTC, locale)?.replace('\u202F', ' ')

        assertThat(at("2026-12-13T09:05:00Z", Locale.UK)).isEqualTo("09:05")
        assertThat(at("2026-12-13T09:05:00Z", Locale.US)).isEqualTo("9:05 AM")
        assertThat(at("2026-03-02T09:00:00Z", Locale.UK)).isEqualTo("2 Mar")
        assertThat(at("2026-03-02T09:00:00Z", Locale.US)).isEqualTo("Mar 2")
        assertThat(at("2025-03-02T09:00:00Z", Locale.UK)).isEqualTo("02/03/2025")
        assertThat(at("2025-03-02T09:00:00Z", Locale.US)).isEqualTo("3/2/2025")
    }

    @Test
    fun `expanded groups list each header`() {
        val groups = content(
            MailRecipients(to = listOf(ReaderAddress("me@example.org")), cc = listOf(ReaderAddress("a@example.org"))),
        ).readerRecipientGroups("me@example.org")

        assertThat(groups.map { it.names }).isEqualTo(listOf(listOf("me"), listOf("a@example.org")))
    }

    @Test
    fun `recipient field parses names and drops case-differing duplicates`() {
        val addresses = parseRecipientField("Alice <a@example.org>, A@Example.org, b@example.org")

        assertThat(addresses.map { it.address }).isEqualTo(listOf("a@example.org", "b@example.org"))
    }

    @Test
    fun `blank recipient field is empty`() {
        assertThat(parseRecipientField("  ")).isEqualTo(emptyList())
    }

    @Test
    fun `recipient field with an entry that has no domain is rejected`() {
        assertFailure { parseRecipientField("a@example.org, nodomain") }.isInstanceOf<IllegalArgumentException>()
    }

    @Test
    fun `recipient field with a non-ASCII address is rejected`() {
        assertFailure { parseRecipientField("ü@example.org") }.isInstanceOf<IllegalArgumentException>()
    }
}
