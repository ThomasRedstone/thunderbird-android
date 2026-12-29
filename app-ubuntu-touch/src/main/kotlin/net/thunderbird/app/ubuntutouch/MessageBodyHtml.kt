package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.Message
import com.fsck.k9.mail.Part
import com.fsck.k9.mail.internet.Viewable
import com.fsck.k9.message.html.HtmlProcessorFactory
import com.fsck.k9.message.html.MessageHeaderLabels
import com.fsck.k9.message.html.ViewableExtractor
import net.thunderbird.core.common.mail.html.HtmlSettings

/** English labels for forwarded-message headers until the app has string resources. */
internal object EnglishMessageHeaderLabels : MessageHeaderLabels {
    override fun messageHeaderFrom() = "From:"
    override fun messageHeaderTo() = "To:"
    override fun messageHeaderCc() = "Cc:"
    override fun messageHeaderDate() = "Sent:"
    override fun messageHeaderSubject() = "Subject:"
    override fun noSubject() = "(No subject)"
}

/**
 * Builds the sanitized, display-ready HTML of a message with Thunderbird's own extractor and sanitizer,
 * the same path the Android reader takes through MessageViewInfoExtractor.
 */
internal class MessageBodyHtml(
    private val htmlProcessorFactory: HtmlProcessorFactory,
    private val fixedWidthFont: () -> Boolean = { false },
) {
    // Clearsigned OpenPGP text is shown as-is until the OpenPGP support is ported.
    private fun extractor(useFixedWidthFont: Boolean) = ViewableExtractor(
        htmlProcessorFactory.create(HtmlSettings(useDarkMode = false, useFixedWidthFont = useFixedWidthFont)),
        EnglishMessageHeaderLabels,
        engineMessageExtractor,
    ) { null }

    /**
     * The sanitized HTML Thunderbird quotes in a reply or forward (its `MessageViewInfo.text`), or null when the
     * message has no HTML part, so a plain-text original is quoted as text only. Images stay as `cid:` references.
     */
    fun htmlForQuote(message: Message): String? {
        val viewables = ArrayList<Viewable>()
        engineMessageExtractor.findViewablesAndAttachments(message, viewables, ArrayList<Part>())
        if (!hasHtmlViewable(viewables)) return null
        return extractor(fixedWidthFont()).extractTextFromViewables(viewables).html
    }

    private fun hasHtmlViewable(viewables: List<Viewable>): Boolean = viewables.any {
        it is Viewable.Html || (it is Viewable.Alternative && it.html.isNotEmpty())
    }

    /** The display HTML, or null when the message has no text or HTML parts. */
    fun render(message: Message): String? {
        val viewables = ArrayList<Viewable>()
        engineMessageExtractor.findViewablesAndAttachments(message, viewables, ArrayList<Part>())
        if (viewables.isEmpty()) return null
        return extractor(fixedWidthFont()).extractTextFromViewables(viewables).html?.let {
            InlineImages.inline(it, message)
        }
    }
}
