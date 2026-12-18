package net.thunderbird.feature.mail.message.composer.response

import com.fsck.k9.mail.Body
import com.fsck.k9.mail.filter.Base64OutputStream
import com.fsck.k9.mail.internet.Headers
import com.fsck.k9.mail.internet.MimeBodyPart
import com.fsck.k9.mail.internet.MimeHeader
import com.fsck.k9.mail.internet.MimeMultipart
import com.fsck.k9.mail.internet.MimeUtility
import com.fsck.k9.mail.internet.SizeAware
import java.io.InputStream
import java.io.OutputStream
import org.apache.james.mime4j.codec.QuotedPrintableOutputStream
import org.apache.james.mime4j.util.MimeUtil

/**
 * A file to send with a message, with no Android `Context` or `Uri` behind it: Android wraps its cached attachment
 * files, Ubuntu Touch wraps the files it imported through Content Hub.
 */
public interface MessageAttachment {
    /** The file name shown to the recipient. */
    public val name: String

    /** The MIME type, or null for `application/octet-stream`. */
    public val mimeType: String?

    /** The size announced in `Content-Disposition`, or null when unknown. */
    public val size: Long?

    /** A new stream over the raw (not yet transfer-encoded) bytes. The caller closes it. */
    public fun openStream(): InputStream

    /** The raw byte count used as the body size; defaults to [size]. */
    public fun contentLength(): Long = size ?: 0L
}

/** The attachment body: raw bytes from [MessageAttachment.openStream], encoded on write like `TempFileBody`. */
public class MessageAttachmentBody(private val attachment: MessageAttachment) : Body, SizeAware {
    private var encoding: String? = null

    override fun getInputStream(): InputStream = attachment.openStream()

    override fun getSize(): Long = attachment.contentLength()

    override fun setEncoding(encoding: String?) {
        this.encoding = encoding
    }

    override fun writeTo(out: OutputStream) {
        attachment.openStream().use { input ->
            val target: OutputStream = when {
                MimeUtil.isBase64Encoding(encoding) -> Base64OutputStream(out)
                MimeUtil.isQuotedPrintableEncoded(encoding) -> QuotedPrintableOutputStream(out, false)
                else -> out
            }
            input.copyTo(target)
            if (target !== out) target.close()
        }
    }
}

/** `MessageBuilder`'s attachment recipe (content type, encoding, disposition) on any [MessageAttachment]. */
public object AttachmentParts {
    public const val ATTACHMENT: String = "attachment"
    public const val INLINE: String = "inline"

    public fun create(
        attachment: MessageAttachment,
        disposition: String = ATTACHMENT,
        contentId: String? = null,
    ): MimeBodyPart {
        val type = attachment.mimeType ?: DEFAULT_MIME_TYPE
        val part = MimeBodyPart.create(MessageAttachmentBody(attachment))
        part.addHeader(MimeHeader.HEADER_CONTENT_TYPE, Headers.contentType(type, attachment.name))
        if (!MimeUtil.isMessage(type)) part.setEncoding(MimeUtility.getEncodingforType(type))
        part.addHeader(
            MimeHeader.HEADER_CONTENT_DISPOSITION,
            Headers.contentDisposition(disposition, attachment.name, attachment.size),
        )
        if (contentId != null) part.addHeader(MimeHeader.HEADER_CONTENT_ID, contentId)
        return part
    }

    /** Thunderbird's text-with-attachments layout: multipart/mixed, the message body first, then each file. */
    public fun mixed(
        text: Body,
        attachments: List<MessageAttachment>,
        container: MimeMultipart = MimeMultipart.newInstance(),
    ): MimeMultipart {
        container.addBodyPart(MimeBodyPart.create(text, "text/plain"))
        attachments.forEach { container.addBodyPart(create(it)) }
        return container
    }

    private const val DEFAULT_MIME_TYPE = "application/octet-stream"
}
