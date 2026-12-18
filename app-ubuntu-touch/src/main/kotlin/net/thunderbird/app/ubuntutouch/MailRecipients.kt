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
import net.thunderbird.feature.mail.message.composer.response.IdentityMatcher
import net.thunderbird.feature.mail.message.composer.response.NonAsciiEmailAddressException
import net.thunderbird.feature.mail.message.composer.response.ReplyToParser
import net.thunderbird.feature.mail.message.composer.response.UserInputEmailAddressParser
import net.thunderbird.feature.mail.message.composer.response.distinctByAddress
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderAddress
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderDateStyle
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderRecipientFormatter
import net.thunderbird.feature.mail.message.reader.api.domain.ReplyActions
import net.thunderbird.feature.mail.message.reader.api.domain.expandedRecipientGroups
import net.thunderbird.feature.mail.message.reader.api.domain.extractDisplayRecipients
import net.thunderbird.feature.mail.message.reader.api.domain.formatIsoDateTime
import net.thunderbird.feature.mail.message.reader.api.domain.readerDateStyle
import net.thunderbird.feature.mail.message.reader.api.domain.replyActionsFor
import net.thunderbird.feature.mail.message.reader.api.domain.summary

private const val ME_TEXT = "me"
private const val MAX_DISPLAY_RECIPIENTS = 5

/** Header addresses of a cached message, in the shape Thunderbird's shared reader header logic works on. */
internal data class MailRecipients(
    val from: List<ReaderAddress> = emptyList(),
    val to: List<ReaderAddress> = emptyList(),
    val cc: List<ReaderAddress> = emptyList(),
    val bcc: List<ReaderAddress> = emptyList(),
) {
    override fun toString(): String = "MailRecipients(redacted)"
}

internal fun mailRecipients(message: Message): MailRecipients = MailRecipients(
    from = message.from.orEmpty().map(Address::toReaderAddress),
    to = message.getRecipients(Message.RecipientType.TO).map(Address::toReaderAddress),
    cc = message.getRecipients(Message.RecipientType.CC).map(Address::toReaderAddress),
    bcc = message.getRecipients(Message.RecipientType.BCC).map(Address::toReaderAddress),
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

/**
 * Reply actions from Thunderbird's own [ReplyToParser] and decision rule. List-Post is not parsed on the phone,
 * so mailing lists reply to From.
 */
internal fun replyActions(message: Message, accountAddress: String?): ReplyActions {
    val matcher = object : IdentityMatcher {
        override fun isAnIdentity(address: Address) = accountAddress != null &&
            address.address.equals(accountAddress, ignoreCase = true)
    }
    val parser = ReplyToParser { emptyArray() }
    val replyTo = parser.getRecipientsToReplyTo(message, matcher)
    val all = parser.getRecipientsToReplyAllTo(message, matcher)
    return replyActionsFor(replyTo.to.size, all.to.size, all.cc.size)
}

private val recipientFieldParser = UserInputEmailAddressParser(silentEngineLogger)

/**
 * The addresses typed into a To/Cc/Bcc field, parsed and filtered by Thunderbird's own
 * [UserInputEmailAddressParser] and de-duplicated. A blank field is empty; text that has an entry the parser
 * rejects (no domain, bad host, non-ASCII address) is an error rather than silently dropped.
 */
internal fun parseRecipientField(text: String): List<Address> {
    if (text.isBlank()) return emptyList()
    val parsed = try {
        recipientFieldParser.parse(text)
    } catch (e: NonAsciiEmailAddressException) {
        throw IllegalArgumentException("Valid recipients are required", e)
    }
    require(parsed.isNotEmpty() && parsed.size == Address.parseUnencoded(text).size) {
        "Valid recipients are required"
    }
    return parsed.distinctByAddress()
}

/** The sender's bare address for the header's second line; null without a parsed From. */
internal fun MailContent.readerSenderAddress(): String? = recipients.from.firstOrNull()?.address?.takeIf {
    it.isNotBlank()
}
