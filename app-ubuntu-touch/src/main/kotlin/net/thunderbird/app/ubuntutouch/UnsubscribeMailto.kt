package net.thunderbird.app.ubuntutouch

import com.fsck.k9.helper.MailtoUnsubscribeUri
import java.net.URI
import java.net.URLDecoder

/**
 * The draft a `mailto:` unsubscribe link asks for, with the recipient, subject and body the link names. Nothing is
 * sent: the draft opens in the composer and the reader taps Send, as Thunderbird's `MessageViewFragment.onUnsubscribe`
 * does for a mailto link.
 */
internal fun MailtoUnsubscribeUri.toSeed(): ResponseSeed {
    val specific = uri.rawSchemeSpecificPart.orEmpty()
    val split = specific.indexOf('?')
    val recipient = decode(if (split < 0) specific else specific.substring(0, split))
    val fields = if (split < 0) {
        emptyList()
    } else {
        specific.substring(split + 1).split('&').mapNotNull { pair ->
            pair.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].lowercase() to decode(it[1]) }
        }
    }

    fun first(name: String) = fields.firstOrNull { it.first == name }?.second.orEmpty()

    fun all(name: String) = fields.filter { it.first == name }.map { it.second }
    return ResponseSeed(
        to = (listOf(recipient) + all("to")).filter { it.isNotBlank() }.joinToString(", "),
        cc = all("cc").joinToString(", "),
        bcc = all("bcc").joinToString(", "),
        subject = first("subject").replace(Regex("[\\r\\n]+"), " "),
        body = first("body").replace("\r\n", "\n"),
    )
}

private fun decode(value: String): String = URLDecoder.decode(value.replace("+", "%2B"), Charsets.UTF_8)

/** The https link of an unsubscribe action, which the reader opens in the browser; never fetched by the app. */
internal fun URI.isBrowserLink(): Boolean = scheme.equals("https", ignoreCase = true)
