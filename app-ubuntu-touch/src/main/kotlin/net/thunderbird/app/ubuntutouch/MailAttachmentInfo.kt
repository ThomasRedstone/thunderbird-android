package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.Message
import com.fsck.k9.mail.Part
import com.fsck.k9.mail.internet.MimeUtility
import java.util.Locale

internal data class MailAttachmentInfo(val displayName: String, val mimeType: String, val size: Long = -1L) {
    override fun toString(): String = "MailAttachmentInfo(redacted)"
}

internal fun attachmentParts(message: Message): List<Part> = mutableListOf<Part>().also {
    engineMessageExtractor.findViewablesAndAttachments(message, null, it)
}

/** Name and type only; the export store does not need the size and must not read the body twice. */
internal fun attachmentInfo(part: Part): MailAttachmentInfo = attachmentInfo(part, withSize = false)

/** As [attachmentInfo], plus the size Android shows: the decoded body size. */
internal fun attachmentInfoWithSize(part: Part): MailAttachmentInfo = attachmentInfo(part, withSize = true)

private fun attachmentInfo(part: Part, withSize: Boolean): MailAttachmentInfo {
    val name = MimeUtility.getHeaderParameter(part.disposition, "filename")
        ?: MimeUtility.getHeaderParameter(part.contentType, "name")
    val mime = part.mimeType?.lowercase(Locale.ROOT)?.takeIf { MIME_TYPE.matches(it) }
        ?: "application/octet-stream"
    val size = (if (withSize) decodedSize(part) else null) ?: dispositionSize(part) ?: -1L
    return MailAttachmentInfo(safeAttachmentName(name), mime, size)
}

private val MIME_TYPE = Regex("[a-z0-9!#$&^_.+-]+/[a-z0-9!#$&^_.+-]+")

/** Android's attachment size: the decoded body size, else the Content-Disposition size parameter. */
private fun decodedSize(part: Part): Long? {
    val body = part.body?.takeIf { it !is Message } ?: return null
    return runCatching {
        MimeUtility.decodeBody(body, silentEngineLogger).use { input ->
            val buffer = ByteArray(COUNT_BUFFER)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
            }
            total
        }
    }.getOrNull()
}

private fun dispositionSize(part: Part): Long? =
    MimeUtility.getHeaderParameter(part.disposition, "size")?.toIntOrNull()?.toLong()

private const val COUNT_BUFFER = 8192
