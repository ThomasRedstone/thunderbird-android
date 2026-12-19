package net.thunderbird.feature.mail.message.composer.response

import com.fsck.k9.mail.Address
import net.thunderbird.core.common.exception.MessagingException
import com.fsck.k9.mail.internet.AddressHeaderBuilder
import com.fsck.k9.mail.internet.MessageIdGenerator
import com.fsck.k9.mail.internet.MimeHeaderEncoder
import com.fsck.k9.mail.internet.MimeMessage
import java.util.Date

/**
 * The header half of Thunderbird's `MessageBuilder`: sent date, From, recipients, subject, read receipt request,
 * User-Agent, Reply-To, threading headers and a generated Message-ID. It has no Android dependency, so both
 * `MessageBuilder` and the Ubuntu Touch composer build their headers here.
 */
public class MessageHeaderBuilder(private val messageIdGenerator: MessageIdGenerator) {
    public var sentDate: Date? = null
    public var hideTimeZone: Boolean = false
    public lateinit var from: Address
    public var to: Array<Address>? = null
    public var cc: Array<Address>? = null
    public var bcc: Array<Address>? = null
    public var subject: String? = null
    public var requestReadReceipt: Boolean = false

    /** The User-Agent value, or null to leave the header out (Thunderbird's "hide user agent" privacy setting). */
    public var userAgent: String? = null
    public var replyTo: Array<Address>? = null
    public var inReplyTo: String? = null
    public var references: String? = null

    @Throws(MessagingException::class)
    public fun build(message: MimeMessage) {
        message.addSentDate(sentDate ?: Date(), hideTimeZone)
        message.setFrom(from)

        setRecipients(message, "To", to)
        setRecipients(message, "CC", cc)
        setRecipients(message, "BCC", bcc)
        message.subject = subject

        if (requestReadReceipt) {
            val encoded = from.toEncodedString()
            message.setHeader("Disposition-Notification-To", encoded)
            message.setHeader("X-Confirm-Reading-To", encoded)
            message.setHeader("Return-Receipt-To", encoded)
        }

        userAgent?.let { message.setHeader("User-Agent", MimeHeaderEncoder.encode("User-Agent", it)) }

        message.replyTo = replyTo

        inReplyTo?.let { message.setInReplyTo(it) }
        references?.let { message.setReferences(it) }

        message.messageId = messageIdGenerator.generateMessageId(message)
    }

    private fun setRecipients(message: MimeMessage, headerName: String, addresses: Array<Address>?) {
        if (!addresses.isNullOrEmpty()) {
            message.setHeader(headerName, AddressHeaderBuilder.createHeaderValue(addresses))
        }
    }
}
