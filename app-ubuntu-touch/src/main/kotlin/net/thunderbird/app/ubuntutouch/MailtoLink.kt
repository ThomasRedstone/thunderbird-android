package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.Address
import com.fsck.k9.mail.internet.MessageIdParser
import com.fsck.k9.mail.internet.MimeHeaderParserException
import java.io.ByteArrayOutputStream
import net.thunderbird.components.core.outcome.fold

/**
 * Thunderbird's `com.fsck.k9.helper.MailTo.parse`, for a plain string. That class takes an `android.net.Uri` and lives
 * in the Android-only `legacy:core`, so the desktop JVM cannot call it; this follows it step by step and uses the
 * same shared pieces ([Address.tryParse], [MessageIdParser]):
 *  - the part before `?` is the first recipient, then the `to` parameters follow;
 *  - parameter names are case-insensitive; `cc`, `bcc` and `to` repeat, `subject`, `body` and `in-reply-to` take
 *    the first value;
 *  - an address list that does not parse is dropped, not guessed at;
 *  - an `in-reply-to` that is not a message id is ignored.
 * Query values decode `+` as a space, as Android's `Uri.getQueryParameters` does; the recipient part does not.
 */
internal fun parseMailto(link: String): ResponseSeed? {
    if (link.length > MAX_LINK_LENGTH || !link.startsWith(MAILTO_PREFIX, ignoreCase = true)) return null
    val specific = link.substring(MAILTO_PREFIX.length).substringBefore('#')
    val split = specific.indexOf('?')
    val recipient = percentDecode(if (split < 0) specific else specific.substring(0, split), plusIsSpace = false)
    val params = if (split < 0) {
        emptyList()
    } else {
        specific.substring(split + 1).split('&').filter { it.isNotEmpty() }.map { pair ->
            val name = pair.substringBefore('=')
            val value = if ('=' in pair) pair.substringAfter('=') else ""
            percentDecode(name, plusIsSpace = true).lowercase() to percentDecode(value, plusIsSpace = true)
        }
    }

    fun all(name: String) = params.filter { it.first == name }.map { it.second }

    fun first(name: String) = all(name).firstOrNull()

    val to = (listOfNotNull(recipient.takeIf { it.isNotEmpty() }) + all("to"))
    val inReplyTo = first("in-reply-to")?.let {
        try {
            MessageIdParser.parseList(it).firstOrNull()
        } catch (_: MimeHeaderParserException) {
            null
        }
    }
    return ResponseSeed(
        to = addresses(to),
        cc = addresses(all("cc")),
        bcc = addresses(all("bcc")),
        // Header fields are one line.
        subject = first("subject").orEmpty().replace(Regex("[\\r\\n]+"), " "),
        body = first("body").orEmpty().replace("\r\n", "\n"),
        inReplyTo = inReplyTo.orEmpty(),
    )
}

private fun addresses(values: List<String>): String {
    if (values.isEmpty()) return ""
    return Address.tryParse(values.joinToString(","))
        .fold(onSuccess = { it }, onFailure = { emptyArray() })
        .joinToString(", ") { it.toEncodedString() }
}

/** Android's `Uri.decode`: UTF-8 percent escapes, a malformed escape stays as written. */
private fun percentDecode(text: String, plusIsSpace: Boolean): String {
    if ('%' !in text && !(plusIsSpace && '+' in text)) return text
    val out = StringBuilder()
    val bytes = ByteArrayOutputStream()

    fun flush() {
        if (bytes.size() > 0) {
            out.append(String(bytes.toByteArray(), Charsets.UTF_8))
            bytes.reset()
        }
    }
    var i = 0
    while (i < text.length) {
        val c = text[i]
        val hex = if (c == '%' && i + 2 < text.length) text.substring(i + 1, i + 3) else null
        val value = hex?.takeIf { h -> h.all { it in "0123456789abcdefABCDEF" } }?.toInt(HEX_RADIX)
        when {
            value != null -> {
                bytes.write(value)
                i += ESCAPE_LENGTH
            }

            else -> {
                flush()
                out.append(if (plusIsSpace && c == '+') ' ' else c)
                i++
            }
        }
    }
    flush()
    return out.toString()
}

private const val MAILTO_PREFIX = "mailto:"
private const val MAX_LINK_LENGTH = 100_000
private const val HEX_RADIX = 16
private const val ESCAPE_LENGTH = 3
