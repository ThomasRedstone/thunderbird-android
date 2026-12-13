package net.thunderbird.feature.mail.message.reader.api.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListDateTimeFormat

class ReaderDateTest {
    private val utc = TimeZone.UTC
    private val now = Instant.parse("2026-12-13T12:00:00Z")

    private fun style(sent: String, format: MessageListDateTimeFormat = MessageListDateTimeFormat.Contextual) =
        readerDateStyle(Instant.parse(sent).toEpochMilliseconds(), format, now, utc)

    @Test
    fun `same day shows the time`() = assertEquals(ReaderDateStyle.Time, style("2026-12-13T01:00:00Z"))

    @Test
    fun `within the past week shows the weekday`() {
        assertEquals(ReaderDateStyle.Weekday, style("2026-12-12T23:00:00Z"))
        assertEquals(ReaderDateStyle.Weekday, style("2026-12-07T09:00:00Z"))
    }

    @Test
    fun `a week or more ago in the same year shows month and day`() =
        assertEquals(ReaderDateStyle.MonthDay, style("2026-12-06T09:00:00Z"))

    @Test
    fun `another year shows a numeric date`() = assertEquals(ReaderDateStyle.NumericDate, style("2025-12-13T09:00:00Z"))

    @Test
    fun `full and ISO settings ignore the age`() {
        assertEquals(ReaderDateStyle.NumericDateTime, style("2026-12-13T01:00:00Z", MessageListDateTimeFormat.Full))
        assertEquals(ReaderDateStyle.Iso, style("2026-12-13T01:00:00Z", MessageListDateTimeFormat.ISO))
    }

    @Test
    fun `ISO text uses the time zone`() {
        val millis = Instant.parse("2026-12-13T23:05:00Z").toEpochMilliseconds()

        assertEquals("2026-12-13 23:05", formatIsoDateTime(millis, utc))
        assertEquals("2026-12-14 00:05", formatIsoDateTime(millis, TimeZone.of("Europe/Paris")))
    }
}
