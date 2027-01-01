package net.thunderbird.feature.mail.message.list.ui.format

import assertk.assertThat
import assertk.assertions.isEqualTo
import java.util.Locale
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListDateTimeFormat

class MessageListDateFormatterTest {
    private val zone = TimeZone.of("Europe/Berlin")
    private val now = Instant.parse("2020-05-17T13:42:00Z")

    private fun at(iso: String) = Instant.parse(iso).toEpochMilliseconds()

    private fun format(timestamp: Long, format: MessageListDateTimeFormat, locale: Locale = Locale.US) =
        formatMessageListDate(timestamp, format, now, zone, locale).replace('\u202F', ' ')

    @Test
    fun `same day shows the time`() {
        assertThat(format(at("2020-05-17T13:41:00Z"), MessageListDateTimeFormat.Contextual)).isEqualTo("3:41 PM")
    }

    @Test
    fun `within a week shows the weekday`() {
        assertThat(format(at("2020-05-15T09:00:00Z"), MessageListDateTimeFormat.Contextual)).isEqualTo("Fri")
    }

    @Test
    fun `earlier this year shows month and day`() {
        assertThat(format(at("2020-03-02T09:00:00Z"), MessageListDateTimeFormat.Contextual)).isEqualTo("Mar 2")
    }

    @Test
    fun `older shows a numeric date with the full year, as DateUtils does`() {
        assertThat(format(at("2019-03-02T09:00:00Z"), MessageListDateTimeFormat.Contextual)).isEqualTo("3/2/2019")
    }

    @Test
    fun `full format shows the numeric date and the time`() {
        assertThat(format(at("2020-05-17T13:41:00Z"), MessageListDateTimeFormat.Full)).isEqualTo("5/17/2020, 3:41 PM")
    }

    @Test
    fun `iso format is year month day and time`() {
        assertThat(format(at("2020-05-17T13:41:00Z"), MessageListDateTimeFormat.ISO)).isEqualTo("2020-05-17 15:41")
    }

    @Test
    fun `en_GB uses a 24-hour time, day before month, and never a US numeric date`() {
        val uk = Locale.UK
        assertThat(format(at("2020-05-17T13:41:00Z"), MessageListDateTimeFormat.Contextual, uk)).isEqualTo("15:41")
        assertThat(format(at("2020-05-15T09:00:00Z"), MessageListDateTimeFormat.Contextual, uk)).isEqualTo("Fri")
        assertThat(format(at("2020-03-02T09:00:00Z"), MessageListDateTimeFormat.Contextual, uk)).isEqualTo("2 Mar")
        assertThat(format(at("2019-03-02T09:00:00Z"), MessageListDateTimeFormat.Contextual, uk))
            .isEqualTo("02/03/2019")
        assertThat(format(at("2020-05-17T13:41:00Z"), MessageListDateTimeFormat.Full, uk))
            .isEqualTo("17/05/2020, 15:41")
    }

    @Test
    fun `the default locale is the format locale`() {
        val display = Locale.getDefault(Locale.Category.DISPLAY)
        val formatLocale = Locale.getDefault(Locale.Category.FORMAT)
        try {
            Locale.setDefault(Locale.Category.DISPLAY, Locale.US)
            Locale.setDefault(Locale.Category.FORMAT, Locale.UK)
            val formatted = formatMessageListDate(at("2020-03-02T09:00:00Z"), now = now, timeZone = zone)
            assertThat(formatted).isEqualTo("2 Mar")
        } finally {
            Locale.setDefault(Locale.Category.DISPLAY, display)
            Locale.setDefault(Locale.Category.FORMAT, formatLocale)
        }
    }
}
