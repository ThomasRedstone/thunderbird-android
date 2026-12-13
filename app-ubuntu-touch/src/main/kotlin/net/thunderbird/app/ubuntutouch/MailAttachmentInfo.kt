package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.Message
import com.fsck.k9.mail.Part
import com.fsck.k9.mail.internet.MimeUtility
import com.fsck.k9.mail.internet.SizeAware
import java.util.Locale

internal data class MailAttachmentInfo(val displayName: String, val mimeType: String, val size: Long = -1L) {
    override fun toString(): String = "MailAttachmentInfo(redacted)"
}

internal fun attachmentParts(message: Message): List<Part> = mutableListOf<Part>().also {
    engineMessageExtractor.findViewablesAndAttachments(message, null, it)
}

internal fun attachmentInfo(part: Part): MailAttachmentInfo {
    val name = MimeUtility.getHeaderParameter(part.disposition, "filename")
        ?: MimeUtility.getHeaderParameter(part.contentType, "name")
    val mime = part.mimeType?.lowercase(Locale.ROOT)?.takeIf { MIME_TYPE.matches(it) }
        ?: "application/octet-stream"
    val size = (part.body as? SizeAware)?.size ?: -1L
    return MailAttachmentInfo(safeAttachmentName(name), mime, size)
}

private val MIME_TYPE = Regex("[a-z0-9!#$&^_.+-]+/[a-z0-9!#$&^_.+-]+")
