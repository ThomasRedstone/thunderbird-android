package net.thunderbird.feature.mail.message.composer.ui

import com.fsck.k9.message.QuotedTextMode

/** A message body divided into what the user wrote and the quoted original below it. */
public data class QuotedTextSplit(val reply: String, val quote: String)

/**
 * Finds the quoted original of a plain-text body.
 *
 * A reply quotes with a trailing run of lines that start with `>`, plus the attribution line ("On ..., X wrote:")
 * directly above it. A forward quotes with the header style: everything from the line that is [headerSeparator]
 * ("-------- Original Message --------", the localized `messageHeaderSeparator`) to the end. Returns `null` when the
 * body has no quote.
 */
public fun splitQuotedText(body: String, headerSeparator: String? = null): QuotedTextSplit? {
    val lines = body.split('\n')
    var first = -1
    var index = lines.lastIndex
    while (index >= 0) {
        val line = lines[index]
        if (line.startsWith(">")) {
            first = index
        } else if (line.isNotBlank()) {
            break
        }
        index--
    }
    if (first < 0) return splitHeaderQuote(lines, headerSeparator)
    val start = if (first > 0 && lines[first - 1].trim().endsWith(":")) first - 1 else first
    return splitAtLine(body, lines, start)
}

private fun splitHeaderQuote(lines: List<String>, headerSeparator: String?): QuotedTextSplit? {
    val separator = headerSeparator?.takeIf { it.isNotBlank() } ?: return null
    val start = lines.indexOfFirst { it.trimEnd('\r') == separator }
    if (start < 0) return null
    return splitAtLine(lines.joinToString("\n"), lines, start)
}

private fun splitAtLine(body: String, lines: List<String>, start: Int): QuotedTextSplit {
    val offset = lines.take(start).sumOf { it.length + 1 }
    return QuotedTextSplit(body.substring(0, offset), body.substring(offset))
}

/**
 * Thunderbird's `QuotedMessagePresenter` starts in [QuotedTextMode.SHOW] for replies and forwards and `NONE` without
 * a quote.
 */
public fun initialQuotedTextMode(body: String, headerSeparator: String? = null): QuotedTextMode =
    if (splitQuotedText(body, headerSeparator) == null) QuotedTextMode.NONE else QuotedTextMode.SHOW

/** The part of [body] to show in the editor: everything, or only the user's own text when the quote is hidden. */
public fun visibleBody(body: String, mode: QuotedTextMode, headerSeparator: String? = null): String =
    if (mode == QuotedTextMode.HIDE) splitQuotedText(body, headerSeparator)?.reply ?: body else body

/** Puts an edited visible part back in front of the quote that was hidden. */
public fun withEditedBody(body: String, mode: QuotedTextMode, edited: String, headerSeparator: String? = null): String =
    if (mode == QuotedTextMode.HIDE) edited + (splitQuotedText(body, headerSeparator)?.quote ?: "") else edited

/** Whether the quote can be shown or hidden (there is one), and the mode a tap on the toggle leads to. */
public fun QuotedTextMode.toggled(): QuotedTextMode = when (this) {
    QuotedTextMode.NONE -> QuotedTextMode.NONE
    QuotedTextMode.SHOW -> QuotedTextMode.HIDE
    QuotedTextMode.HIDE -> QuotedTextMode.SHOW
}
