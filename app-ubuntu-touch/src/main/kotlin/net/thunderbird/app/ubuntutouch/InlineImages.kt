package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.Multipart
import com.fsck.k9.mail.Part
import com.fsck.k9.mail.internet.MimeUtility
import java.io.IOException
import java.util.Base64
import net.thunderbird.core.common.exception.MessagingException
import org.jsoup.Jsoup

/**
 * Replaces `cid:` image references with data: URIs taken from the message's own parts, so a locked-down viewer
 * that never reads files can still show embedded pictures. Android serves the same parts through a content
 * provider (AttachmentResolver); the part walk here is the same.
 */
internal object InlineImages {
    // SVG can carry script and external references, so only raster types are embedded.
    private val RASTER_TYPES = setOf("image/png", "image/jpeg", "image/gif", "image/webp", "image/bmp")
    const val MAX_IMAGE_BYTES = 2 * 1024 * 1024
    const val MAX_TOTAL_BYTES = 8 * 1024 * 1024

    fun inline(html: String, message: Part): String {
        val parts = if (html.contains("cid:", ignoreCase = true)) contentIdParts(message) else emptyMap()
        if (parts.isEmpty()) return html
        val document = Jsoup.parse(html)
        var total = 0
        val encoded = HashMap<String, String?>()
        for (image in document.select("img[src]")) {
            val src = image.attr("src")
            if (!src.startsWith("cid:", ignoreCase = true)) continue
            val id = src.substring("cid:".length)
            val uri = encoded.getOrPut(id) {
                val part = parts[id] ?: return@getOrPut null
                val bytes = decode(part, minOf(MAX_IMAGE_BYTES, MAX_TOTAL_BYTES - total)) ?: return@getOrPut null
                total += bytes.size
                "data:${part.mimeType.lowercase()};base64," + Base64.getEncoder().encodeToString(bytes)
            }
            if (uri != null) image.attr("src", uri)
        }
        document.outputSettings().prettyPrint(false)
        return document.outerHtml()
    }

    private fun contentIdParts(root: Part): Map<String, Part> {
        val result = HashMap<String, Part>()
        val pending = ArrayDeque<Part>().apply { add(root) }
        while (pending.isNotEmpty()) {
            val part = pending.removeLast()
            val body = part.body
            if (body is Multipart) {
                pending.addAll(body.bodyParts)
            } else {
                val id = part.contentId ?: continue
                if (part.mimeType.lowercase() in RASTER_TYPES) result.putIfAbsent(id, part)
            }
        }
        return result
    }

    /** The decoded bytes, or null when they are missing, unreadable or larger than [limit]. */
    private fun decode(part: Part, limit: Int): ByteArray? {
        val body = part.body.takeIf { limit > 0 } ?: return null
        return try {
            MimeUtility.decodeBody(body, silentEngineLogger).use { input ->
                val bytes = input.readNBytes(limit + 1)
                bytes.takeIf { it.isNotEmpty() && it.size <= limit }
            }
        } catch (_: MessagingException) {
            null
        } catch (_: IOException) {
            null
        }
    }
}
