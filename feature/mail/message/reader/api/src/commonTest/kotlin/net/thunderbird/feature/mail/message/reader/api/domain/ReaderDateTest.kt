package net.thunderbird.feature.mail.message.reader.api.domain

import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListDateTimeFormat

class ReaderDateTest {
    private val utc = TimeZone.UTC
    private val now = Instant.parse("2026-12-13T12:00:00Z")

    private fun style(sent: String, format: MessageListDateTimeFormat = MessageListDateTimeFormat.Contextual) =
        readerDateStyle(Instant.parse(sent).toEpochMilliseconds(), format, now, utc)

    @Test
    fun `same day shows the time`() = assertThat(style("2026-12-13T01:00:00Z")).isEqualTo(ReaderDateStyle.Time)

    @Test
    fun `within the past week shows the weekday`() {
        assertThat(style("2026-12-12T23:00:00Z")).isEqualTo(ReaderDateStyle.Weekday)
        assertThat(style("2026-12-07T09:00:00Z")).isEqualTo(ReaderDateStyle.Weekday)
    }

    @Test
    fun `a week or more ago in the same year shows month and day`() =
        assertThat(style("2026-12-06T09:00:00Z")).isEqualTo(ReaderDateStyle.MonthDay)

    @Test
    fun `another year shows a numeric date`() =
        assertThat(style("2025-12-13T09:00:00Z")).isEqualTo(ReaderDateStyle.NumericDate)

    @Test
    fun `full and ISO settings ignore the age`() {
        assertThat(style("2026-12-13T01:00:00Z", MessageListDateTimeFormat.Full))
            .isEqualTo(ReaderDateStyle.NumericDateTime)
        assertThat(style("2026-12-13T01:00:00Z", MessageListDateTimeFormat.ISO)).isEqualTo(ReaderDateStyle.Iso)
    }

    @Test
    fun `ISO text uses the time zone`() {
        val millis = Instant.parse("2026-12-13T23:05:00Z").toEpochMilliseconds()

        assertThat(formatIsoDateTime(millis, utc)).isEqualTo("2026-12-13 23:05")
        assertThat(formatIsoDateTime(millis, TimeZone.of("Europe/Paris"))).isEqualTo("2026-12-14 00:05")
    }
}
