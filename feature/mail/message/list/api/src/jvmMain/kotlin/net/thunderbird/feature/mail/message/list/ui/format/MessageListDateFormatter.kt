package net.thunderbird.feature.mail.message.list.ui.format

import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListDateTimeFormat
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderDateStyle
import net.thunderbird.feature.mail.message.reader.api.domain.formatIsoDateTime
import net.thunderbird.feature.mail.message.reader.api.domain.readerDateStyle

/**
 * JVM rendering of Thunderbird's message list date rules.
 *
 * [readerDateStyle] decides which parts of the date show (the rules moved from the Android
 * `RelativeDateTimeFormatter`); this renders that choice with `java.time` where Android uses `DateUtils`. Each style
 * asks the locale's own pattern for the fields `DateUtils` shows (CLDR skeletons, as `DateUtils` does through ICU):
 * "Mar 2" and "3/2/2019" in en_US, "2 Mar" and "02/03/2019" in en_GB. [locale] defaults to the format locale, which
 * follows `LC_TIME` where the host sets it.
 */
fun formatMessageListDate(
    timestamp: Long,
    dateTimeFormat: MessageListDateTimeFormat = MessageListDateTimeFormat.Contextual,
    now: Instant = Clock.System.now(),
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
    locale: Locale = Locale.getDefault(Locale.Category.FORMAT),
): String {
    val formatter = when (readerDateStyle(timestamp, dateTimeFormat, now, timeZone)) {
        ReaderDateStyle.Time -> DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)

        // SHOW_WEEKDAY | ABBREV_WEEKDAY
        ReaderDateStyle.Weekday -> DateTimeFormatter.ofLocalizedPattern("EEE")

        // SHOW_DATE | ABBREV_MONTH
        ReaderDateStyle.MonthDay -> DateTimeFormatter.ofLocalizedPattern("MMMd")

        // SHOW_DATE | SHOW_YEAR | NUMERIC_DATE: a four-digit year, as DateUtils shows
        ReaderDateStyle.NumericDate -> DateTimeFormatter.ofLocalizedPattern("yMd")

        // the same with SHOW_TIME, in the locale's own clock
        ReaderDateStyle.NumericDateTime -> DateTimeFormatter.ofLocalizedPattern("yMdjm")

        ReaderDateStyle.Iso -> return formatIsoDateTime(timestamp, timeZone)
    }
    val local = java.time.Instant.ofEpochMilli(timestamp).atZone(ZoneId.of(timeZone.id))
    return formatter.withLocale(locale).format(local)
}
