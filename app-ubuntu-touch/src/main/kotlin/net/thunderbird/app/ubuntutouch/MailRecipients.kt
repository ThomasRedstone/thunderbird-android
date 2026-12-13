package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.Address
import com.fsck.k9.mail.Message
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderAddress
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderRecipientFormatter
import net.thunderbird.feature.mail.message.reader.api.domain.extractDisplayRecipients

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
        formatter = ReaderRecipientFormatter(ME_TEXT),
        meText = ME_TEXT,
        maxNumberOfDisplayRecipients = MAX_DISPLAY_RECIPIENTS,
    ).summary()
}
