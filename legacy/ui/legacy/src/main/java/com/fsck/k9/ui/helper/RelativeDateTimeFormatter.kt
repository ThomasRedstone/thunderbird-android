package com.fsck.k9.ui.helper

import android.content.Context
import android.text.format.DateUtils
import android.text.format.DateUtils.FORMAT_ABBREV_MONTH
import android.text.format.DateUtils.FORMAT_ABBREV_WEEKDAY
import android.text.format.DateUtils.FORMAT_NUMERIC_DATE
import android.text.format.DateUtils.FORMAT_SHOW_DATE
import android.text.format.DateUtils.FORMAT_SHOW_TIME
import android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY
import android.text.format.DateUtils.FORMAT_SHOW_YEAR
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListDateTimeFormat
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderDateStyle
import net.thunderbird.feature.mail.message.reader.api.domain.formatIsoDateTime
import net.thunderbird.feature.mail.message.reader.api.domain.readerDateStyle

/**
 * Formatter to describe timestamps as a time relative to now.
 *
 * @param context The context to use for formatting dates.
 * @param clock The clock to use for getting the current time.
 */
class RelativeDateTimeFormatter(
    private val context: Context,
    private val clock: Clock,
) {
    /**
     * Format a date using the given [dateTimeFormat].
     *
     * @param timestamp The timestamp to format.
     * @param dateTimeFormat The date format to use.
     */
    fun formatDate(
        timestamp: Long,
        dateTimeFormat: MessageListDateTimeFormat,
    ): String {
        val timeZone = TimeZone.currentSystemDefault()
        val now = clock.now()

        return formatDate(
            timestamp = timestamp,
            dateTimeFormat = dateTimeFormat,
            now = now,
            timeZone = timeZone,
        )
    }

    private fun formatDate(
        timestamp: Long,
        dateTimeFormat: MessageListDateTimeFormat,
        now: Instant,
        timeZone: TimeZone,
    ): String {
        val flags = when (readerDateStyle(timestamp, dateTimeFormat, now, timeZone)) {
            ReaderDateStyle.Time -> FORMAT_SHOW_TIME
            ReaderDateStyle.Weekday -> FORMAT_SHOW_WEEKDAY or FORMAT_ABBREV_WEEKDAY
            ReaderDateStyle.MonthDay -> FORMAT_SHOW_DATE or FORMAT_ABBREV_MONTH
            ReaderDateStyle.NumericDate -> FORMAT_SHOW_DATE or FORMAT_SHOW_YEAR or FORMAT_NUMERIC_DATE
            ReaderDateStyle.NumericDateTime ->
                FORMAT_SHOW_TIME or FORMAT_SHOW_DATE or FORMAT_SHOW_YEAR or FORMAT_NUMERIC_DATE
            ReaderDateStyle.Iso -> return formatIsoDateTime(timestamp, timeZone)
        }
        return DateUtils.formatDateRange(context, timestamp, timestamp, flags)
    }
}
