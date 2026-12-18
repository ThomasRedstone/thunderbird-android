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
 * `RelativeDateTimeFormatter`); this renders that choice with `java.time` where Android uses `DateUtils`.
 */
fun formatMessageListDate(
    timestamp: Long,
    dateTimeFormat: MessageListDateTimeFormat = MessageListDateTimeFormat.Contextual,
    now: Instant = Clock.System.now(),
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
    locale: Locale = Locale.getDefault(),
): String {
    val formatter = when (readerDateStyle(timestamp, dateTimeFormat, now, timeZone)) {
        ReaderDateStyle.Time -> DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        ReaderDateStyle.Weekday -> DateTimeFormatter.ofPattern("EEE")
        ReaderDateStyle.MonthDay -> DateTimeFormatter.ofPattern("MMM d")
        ReaderDateStyle.NumericDate -> DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)
        ReaderDateStyle.NumericDateTime -> DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
        ReaderDateStyle.Iso -> return formatIsoDateTime(timestamp, timeZone)
    }
    val local = java.time.Instant.ofEpochMilli(timestamp).atZone(ZoneId.of(timeZone.id))
    return formatter.withLocale(locale).format(local)
}
