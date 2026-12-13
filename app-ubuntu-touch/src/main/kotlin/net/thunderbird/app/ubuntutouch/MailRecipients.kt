package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.Address
import com.fsck.k9.mail.Message
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListDateTimeFormat
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderAddress
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderDateStyle
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderRecipientFormatter
import net.thunderbird.feature.mail.message.reader.api.domain.ReplyActions
import net.thunderbird.feature.mail.message.reader.api.domain.expandedRecipientGroups
import net.thunderbird.feature.mail.message.reader.api.domain.extractDisplayRecipients
import net.thunderbird.feature.mail.message.reader.api.domain.formatIsoDateTime
import net.thunderbird.feature.mail.message.reader.api.domain.readerDateStyle
import net.thunderbird.feature.mail.message.reader.api.domain.replyActionsFor
import net.thunderbird.feature.mail.message.reader.api.domain.replyAllRecipients
import net.thunderbird.feature.mail.message.reader.api.domain.replyToRecipients
import net.thunderbird.feature.mail.message.reader.api.domain.summary

private const val ME_TEXT = "me"
private const val MAX_DISPLAY_RECIPIENTS = 5

/** Header addresses of a cached message, in the shape Thunderbird's shared reader header logic works on. */
internal data class MailRecipients(
    val from: List<ReaderAddress> = emptyList(),
    val to: List<ReaderAddress> = emptyList(),
    val cc: List<ReaderAddress> = emptyList(),
    val bcc: List<ReaderAddress> = emptyList(),
    val replyTo: List<ReaderAddress> = emptyList(),
) {
    override fun toString(): String = "MailRecipients(redacted)"
}

internal fun mailRecipients(message: Message): MailRecipients = MailRecipients(
    from = message.from.orEmpty().map(Address::toReaderAddress),
    to = message.getRecipients(Message.RecipientType.TO).map(Address::toReaderAddress),
    cc = message.getRecipients(Message.RecipientType.CC).map(Address::toReaderAddress),
    bcc = message.getRecipients(Message.RecipientType.BCC).map(Address::toReaderAddress),
    replyTo = message.replyTo.orEmpty().map(Address::toReaderAddress),
)

private fun Address.toReaderAddress() = ReaderAddress(address.orEmpty(), personal)

/** Sender as Thunderbird's message view names it; falls back to the list's raw sender text without a parsed From. */
internal fun MailContent.readerSender(): String {
    val names = recipients.from.map(ReaderRecipientFormatter(ME_TEXT)::displayName)
    return if (names.isEmpty()) summary.sender else names.joinToString()
}

/** The collapsed recipient line of Thunderbird's message header; [accountAddress] is the user's own identity. */
internal fun MailContent.readerRecipients(accountAddress: String?): String? {
    val all = recipients.to + recipients.cc + recipients.bcc
    if (all.isEmpty()) return null
    return extractDisplayRecipients(
        to = recipients.to,
        cc = recipients.cc,
        bcc = recipients.bcc,
        isIdentity = { accountAddress != null && it.address.equals(accountAddress, ignoreCase = true) },
        identityName = { ME_TEXT },
        displayName = ReaderRecipientFormatter(ME_TEXT)::displayName,
        maxNumberOfDisplayRecipients = MAX_DISPLAY_RECIPIENTS,
    ).summary()
}

/** Every recipient by header for the expanded reader header. */
internal fun MailContent.readerRecipientGroups(accountAddress: String?) = expandedRecipientGroups(
    to = recipients.to,
    cc = recipients.cc,
    bcc = recipients.bcc,
    isIdentity = { accountAddress != null && it.address.equals(accountAddress, ignoreCase = true) },
    formatter = ReaderRecipientFormatter(ME_TEXT),
    meText = ME_TEXT,
)

/** The sent date as Thunderbird's contextual message-view style, localized by the JVM. */
internal fun MailContent.readerDate(
    now: Instant = Clock.System.now(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
    locale: Locale = Locale.getDefault(),
): String? {
    val timestamp = summary.effectiveDate ?: return null
    val local = java.time.Instant.ofEpochMilli(timestamp).atZone(java.time.ZoneId.of(zone.id))
    val formatter = when (readerDateStyle(timestamp, MessageListDateTimeFormat.Contextual, now, zone)) {
        ReaderDateStyle.Time -> DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        ReaderDateStyle.Weekday -> DateTimeFormatter.ofPattern("EEE")
        ReaderDateStyle.MonthDay -> DateTimeFormatter.ofPattern("MMM d")
        ReaderDateStyle.NumericDate -> DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)
        ReaderDateStyle.NumericDateTime -> DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
        ReaderDateStyle.Iso -> null
    }
    return formatter?.withLocale(locale)?.format(local) ?: formatIsoDateTime(timestamp, zone)
}

/** Reply actions by Thunderbird's rules; List-Post is not cached on the phone, so mailing lists reply to From. */
internal fun MailContent.readerReplyActions(accountAddress: String?): ReplyActions {
    fun mine(address: ReaderAddress) = accountAddress != null && address.address.equals(accountAddress, true)
    val replyTo = replyToRecipients(recipients.replyTo, emptyList(), recipients.from, recipients.to) { it.any(::mine) }
    val all = with(recipients) {
        replyAllRecipients(replyTo, emptyList(), from, to, cc, { it.any(::mine) }, ::mine)
    }
    return replyActionsFor(replyTo.size, all.to.size, all.cc.size)
}
