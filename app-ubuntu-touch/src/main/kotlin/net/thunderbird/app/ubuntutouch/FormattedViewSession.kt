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
 * open. [show] and [close] are called on [scope]'s thread, which also follows [state].
 */
internal class FormattedViewSession(
    private val viewer: MessageHtmlViewer,
    private val scope: CoroutineScope,
    state: Flow<LiveMailState>,
) {
    /** The message (account and id) last sent to the formatted view, until it is closed. */
    private var shown: Any? = null

    init {
        scope.launch { state.map { it.openMessageKey() }.distinctUntilChanged().collect(::showing) }
    }

    fun show(current: LiveMailState, remoteImages: ReaderRemoteContentChoice, onFailure: (MailContent) -> Unit) {
        current.openMessageKey()?.let { shown = it }
        showFormattedView(scope, viewer, current.content, remoteImages, onFailure)
    }

    private fun showing(message: Any?) {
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
