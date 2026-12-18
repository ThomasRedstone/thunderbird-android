package net.thunderbird.feature.mail.message.composer.ui

import com.fsck.k9.message.QuotedTextMode

/** A message body divided into what the user wrote and the quoted original below it. */
public data class QuotedTextSplit(val reply: String, val quote: String)

/**
 * Finds the quoted original at the end of a plain-text reply body: the trailing run of lines that start with `>`,
 * plus the attribution line ("On ..., X wrote:") directly above it. Returns `null` when the body has no quote.
 */
public fun splitQuotedText(body: String): QuotedTextSplit? {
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
    if (first < 0) return null
    val start = if (first > 0 && lines[first - 1].trim().endsWith(":")) first - 1 else first
    val offset = lines.take(start).sumOf { it.length + 1 }
    return QuotedTextSplit(body.substring(0, offset), body.substring(offset))
}

/** Thunderbird's `QuotedMessagePresenter` starts in [QuotedTextMode.SHOW] for replies and `NONE` without a quote. */
public fun initialQuotedTextMode(body: String): QuotedTextMode =
    if (splitQuotedText(body) == null) QuotedTextMode.NONE else QuotedTextMode.SHOW

/** The part of [body] to show in the editor: everything, or only the user's own text when the quote is hidden. */
public fun visibleBody(body: String, mode: QuotedTextMode): String =
    if (mode == QuotedTextMode.HIDE) splitQuotedText(body)?.reply ?: body else body

/** Puts an edited visible part back in front of the quote that was hidden. */
public fun withEditedBody(body: String, mode: QuotedTextMode, edited: String): String =
    if (mode == QuotedTextMode.HIDE) edited + (splitQuotedText(body)?.quote ?: "") else edited

/** Whether the quote can be shown or hidden (there is one), and the mode a tap on the toggle leads to. */
public fun QuotedTextMode.toggled(): QuotedTextMode = when (this) {
    QuotedTextMode.NONE -> QuotedTextMode.NONE
    QuotedTextMode.SHOW -> QuotedTextMode.HIDE
    QuotedTextMode.HIDE -> QuotedTextMode.SHOW
}
