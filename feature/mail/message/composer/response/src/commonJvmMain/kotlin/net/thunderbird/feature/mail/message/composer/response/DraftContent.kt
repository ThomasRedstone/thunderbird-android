package net.thunderbird.feature.mail.message.composer.response

import com.fsck.k9.mail.Body
import com.fsck.k9.mail.Message
import com.fsck.k9.mail.Part
import com.fsck.k9.mail.internet.MessageExtractor
import com.fsck.k9.mail.internet.MimeUtility
import com.fsck.k9.mail.internet.Viewable
import com.fsck.k9.message.html.HtmlConverter
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale
import net.thunderbird.components.core.logging.Logger

/** One file of a saved draft, decoded: what Thunderbird's `AttachmentPresenter` adds back to the composer. */
public class DraftAttachment(
    public val name: String,
    public val mimeType: String,
    public val bytes: ByteArray,
    /** The `Content-ID` of an inline part (an image the HTML body refers to by `cid:`), without angle brackets. */
    public val contentId: String? = null,
    public val inline: Boolean = false,
) {
    override fun toString(): String = "DraftAttachment(size=${bytes.size})"
}

/**
 * What a composer needs of a saved draft message: the plain text, the HTML part when the draft has one, and the files.
 * [html] is null for a text-only draft.
 */
public class DraftContent(
    public val text: String,
    public val html: String?,
    public val attachments: List<DraftAttachment>,
) {
    override fun toString(): String = "DraftContent(redacted)"
}

/** Thrown when an attachment is larger than the caller allows, so a reopened draft never silently drops a file. */
public class DraftAttachmentTooLargeException(limit: Long) :
    IOException("A draft attachment is larger than $limit bytes")

/**
 * Reads a saved draft the way Thunderbird's message view and `MessageCompose` do for `EDIT_DRAFT`: the body parts come
 * from `MessageExtractor.findViewablesAndAttachments` (the plain-text alternative, else the HTML part converted to
 * text), the files from the same walk's non-viewable parts, decoded from their transfer encoding.
 */
public class DraftContentReader(private val extractor: MessageExtractor, private val logger: Logger) {
    public fun read(message: Message, maxAttachmentBytes: Long = Long.MAX_VALUE): DraftContent {
        val viewables = mutableListOf<Viewable>()
        val files = mutableListOf<Part>()
        extractor.findViewablesAndAttachments(message, viewables, files)

        val textParts = textParts(viewables)
        val htmlParts = htmlParts(viewables)
        val html = htmlParts.takeIf { it.isNotEmpty() }?.joinToString("\n") { extractor.getTextFromPart(it).orEmpty() }
        val text = when {
            textParts.isNotEmpty() -> textParts.joinToString("\n") { extractor.getTextFromPart(it).orEmpty() }
            html != null -> HtmlConverter.htmlToText(html)
            else -> ""
        }
        // An HTML part that stands next to separate plain-text parts is not an alternative of them: leave it as text.
        val keptHtml = html?.takeIf { standaloneTextParts(viewables).isEmpty() }
        return DraftContent(text, keptHtml, files.map { attachment(it, maxAttachmentBytes) })
    }

    private fun attachment(part: Part, limit: Long): DraftAttachment {
        val name = MimeUtility.getHeaderParameter(part.disposition, "filename")
            ?: MimeUtility.getHeaderParameter(part.contentType, "name")
        val type = part.mimeType?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() } ?: DEFAULT_MIME_TYPE
        val contentId = part.getHeader("Content-ID").firstOrNull()?.trim()?.removePrefix("<")?.removeSuffix(">")
        val inline = part.disposition?.trimStart()?.startsWith("inline", ignoreCase = true) == true
        return DraftAttachment(
            name?.takeIf {
                it.isNotBlank()
            } ?: "attachment",
            type,
            bytesOf(part, limit),
            contentId,
            inline,
        )
    }

    private fun bytesOf(part: Part, limit: Long): ByteArray {
        val body: Body = checkNotNull(part.body) { "Attachment body absent" }
        val out = ByteArrayOutputStream()
        val bounded = object : java.io.OutputStream() {
            override fun write(b: Int) {
                if (out.size() + 1L > limit) throw DraftAttachmentTooLargeException(limit)
                out.write(b)
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                if (out.size() + len.toLong() > limit) throw DraftAttachmentTooLargeException(limit)
                out.write(b, off, len)
            }
        }
        if (body is Message) {
            // A forwarded message attached as a file: serialised whole, as Thunderbird keeps it.
            body.writeTo(bounded)
        } else {
            MimeUtility.decodeBody(body, logger).use { it.copyTo(bounded) }
        }
        return out.toByteArray()
    }

    private fun textParts(viewables: List<Viewable>): List<Part> = viewables.flatMap {
        when (it) {
            is Viewable.Text -> listOf(it.part)
            is Viewable.Alternative -> textParts(it.text)
            else -> emptyList()
        }
    }

    private fun standaloneTextParts(viewables: List<Viewable>): List<Part> =
        viewables.filterIsInstance<Viewable.Text>().map { it.part }

    private fun htmlParts(viewables: List<Viewable>): List<Part> = viewables.flatMap {
        when (it) {
            is Viewable.Html -> listOf(it.part)
            is Viewable.Alternative -> htmlParts(it.html)
            else -> emptyList()
        }
    }

    private companion object {
        const val DEFAULT_MIME_TYPE = "application/octet-stream"
    }
}
