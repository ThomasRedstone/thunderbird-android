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

    private fun format(timestamp: Long, format: MessageListDateTimeFormat) =
        
        formatMessageListDate(timestamp, format, now, zone, Locale.US).replace('\u202F', ' ')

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
    fun `older shows a numeric date`() {
        assertThat(format(at("2019-03-02T09:00:00Z"), MessageListDateTimeFormat.Contextual)).isEqualTo("3/2/19")
    }

    @Test
    fun `iso format is year month day and time`() {
        assertThat(format(at("2020-05-17T13:41:00Z"), MessageListDateTimeFormat.ISO)).isEqualTo("2020-05-17 15:41")
    }
}
