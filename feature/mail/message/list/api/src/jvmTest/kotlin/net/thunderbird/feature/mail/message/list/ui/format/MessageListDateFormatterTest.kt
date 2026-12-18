package net.thunderbird.feature.mail.message.list.ui.format

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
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
        assertEquals("3:41 PM", format(at("2020-05-17T13:41:00Z"), MessageListDateTimeFormat.Contextual))
    }

    @Test
    fun `within a week shows the weekday`() {
        assertEquals("Fri", format(at("2020-05-15T09:00:00Z"), MessageListDateTimeFormat.Contextual))
    }

    @Test
    fun `earlier this year shows month and day`() {
        assertEquals("Mar 2", format(at("2020-03-02T09:00:00Z"), MessageListDateTimeFormat.Contextual))
    }

    @Test
    fun `older shows a numeric date`() {
        assertEquals("3/2/19", format(at("2019-03-02T09:00:00Z"), MessageListDateTimeFormat.Contextual))
    }

    @Test
    fun `iso format is year month day and time`() {
        assertEquals("2020-05-17 15:41", format(at("2020-05-17T13:41:00Z"), MessageListDateTimeFormat.ISO))
    }
}
