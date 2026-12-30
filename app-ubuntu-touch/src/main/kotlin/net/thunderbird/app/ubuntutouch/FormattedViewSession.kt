package net.thunderbird.app.ubuntutouch

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderRemoteContentChoice

/**
 * Opens the reader's formatted view and ends it once the reader no longer shows that message (back to the list, another
 * message, another account), so that its web engine does not stay in memory, suspended, after the user switched back
 * to the mail window without closing it. Staying on the message (a reload, a flag change, the full download) leaves it
 * open. A message with more formatting than [FORMATTED_VIEW_MARKUP_LIMIT] is first only announced: the web engine's
 * memory grows with it, and the text view, which is already shown, holds the same text. Asking again opens it anyway.
 * [show] and [close] are called on [scope]'s thread, which also follows [state].
 */
internal class FormattedViewSession(
    private val viewer: MessageHtmlViewer,
    private val scope: CoroutineScope,
    state: Flow<LiveMailState>,
) {
    /** The message (account and id) last sent to the formatted view, until it is closed. */
    private var shown: Any? = null

    /** The open message, once the reader was told that its formatted view is large; asking again then opens it. */
    private var warned: Any? = null

    init {
        scope.launch { state.map { it.openMessageKey() }.distinctUntilChanged().collect(::showing) }
    }

    /** [onNotice] gets a notice for the reader, about [MailContent] (which may no longer be the one shown). */
    fun show(current: LiveMailState, remoteImages: ReaderRemoteContentChoice, onNotice: (MailContent, String) -> Unit) {
        val content = current.content ?: return
        val key = current.openMessageKey()
        val markup = content.html?.let(::formattingLength) ?: 0
        if (markup > FORMATTED_VIEW_MARKUP_LIMIT && warned != key) {
            warned = key
            onNotice(content, formattedViewLarge(markup))
            return
        }
        shown = key
        showFormattedView(scope, viewer, content, remoteImages) { onNotice(it, FORMATTED_VIEW_UNAVAILABLE) }
    }

    private fun showing(message: Any?) {
        if (message != warned) warned = null
        val formatted = shown ?: return
        if (message == formatted) return
        shown = null
        viewer.close()
    }

    /** The reader is closing. */
    fun close() {
        if (shown == null) return
        shown = null
        viewer.close()
    }
}

/** The open message's identity: account and id, so a reload of the same message keeps the view. */
private fun LiveMailState.openMessageKey(): Any? = content?.let { account to it.summary.id }

/**
 * Beyond this many characters of HTML, embedded pictures left out, the formatted view is only opened when asked twice.
 * The helper's memory grew by about 50 MB per MB of it, from about 355 MB for any message (Qt 6.10 on a PC: 410 MB at
 * 1 MB, 460 MB at 2, 560 MB at 4, 865 MB at 10), while embedded pictures, decoded at the size shown, barely count.
 * Newsletters have well under 1 MB; at 2 MB the view costs at most about a third more than the smallest message.
 */
internal const val FORMATTED_VIEW_MARKUP_LIMIT = 2 * 1024 * 1024

private const val CHARS_PER_MB = 1024 * 1024

internal fun formattedViewLarge(markup: Int): String {
    val megabytes = (markup + CHARS_PER_MB / 2) / CHARS_PER_MB
    return "This message has about $megabytes MB of formatting, so the formatted view would need a lot of memory. " +
        "The text view is shown. Tap Formatted view again to open it anyway."
}

/** Embedded pictures (data: URIs, as [InlineImages] leaves them) are decoded at the size shown: they barely count. */
private val embeddedData = Regex("""data:[^"'\s)>]*""")

/** The HTML's length without its embedded pictures: what the helper's memory follows. */
internal fun formattingLength(html: String): Int =
    html.length - embeddedData.findAll(html).sumOf { it.value.length }
