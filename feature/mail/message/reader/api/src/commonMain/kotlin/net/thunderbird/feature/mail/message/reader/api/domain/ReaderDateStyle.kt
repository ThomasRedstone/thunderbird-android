package net.thunderbird.feature.mail.message.reader.api.domain

import kotlin.time.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.daysUntil
import kotlinx.datetime.format.char
import kotlinx.datetime.toLocalDateTime
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListDateTimeFormat

/** Which parts of a timestamp a header shows. The platform renders the localized text for it. */
enum class ReaderDateStyle {
    /** Same day: just the time. */
    Time,

    /** Within the past week: abbreviated weekday. */
    Weekday,

    /** Same year: abbreviated month and day. */
    MonthDay,

    /** Older: numeric date with year. */
    NumericDate,

    /** Full numeric date and time. */
    NumericDateTime,

    /** ISO style `2026-12-13 14:05`; already final text, see [formatIsoDateTime]. */
    Iso,
}

private const val DAYS_PER_WEEK = 7

/** Thunderbird's message list and message view date rules, moved from the Android `RelativeDateTimeFormatter`. */
fun readerDateStyle(
    timestamp: Long,
    dateTimeFormat: MessageListDateTimeFormat,
    now: Instant,
    timeZone: TimeZone,
): ReaderDateStyle = when (dateTimeFormat) {
    MessageListDateTimeFormat.Contextual -> {
        val date = Instant.fromEpochMilliseconds(timestamp).toLocalDateTime(timeZone)
        val today = now.toLocalDateTime(timeZone)
        when {
            date.date == today.date -> ReaderDateStyle.Time
            date.date.daysUntil(today.date) in 1 until DAYS_PER_WEEK -> ReaderDateStyle.Weekday
            date.year == today.year -> ReaderDateStyle.MonthDay
            else -> ReaderDateStyle.NumericDate
        }
    }

    MessageListDateTimeFormat.Full -> ReaderDateStyle.NumericDateTime

    MessageListDateTimeFormat.ISO -> ReaderDateStyle.Iso
}

private val isoDateTimeFormat = LocalDateTime.Format {
    year()
    char('-')
    monthNumber()
    char('-')
    day()
    char(' ')
    hour()
    char(':')
    minute()
}

fun formatIsoDateTime(timestamp: Long, timeZone: TimeZone): String =
    isoDateTimeFormat.format(Instant.fromEpochMilliseconds(timestamp).toLocalDateTime(timeZone))
