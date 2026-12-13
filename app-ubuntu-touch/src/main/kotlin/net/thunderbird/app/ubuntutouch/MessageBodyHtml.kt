package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.Message
import com.fsck.k9.mail.Part
import com.fsck.k9.mail.internet.MessageExtractor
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
internal class MessageBodyHtml(htmlProcessorFactory: HtmlProcessorFactory) {
    // Clearsigned OpenPGP text is shown as-is until the OpenPGP support is ported.
    private val extractor = ViewableExtractor(
        htmlProcessorFactory.create(HtmlSettings(useDarkMode = false, useFixedWidthFont = false)),
        EnglishMessageHeaderLabels,
    ) { null }

    /** The display HTML, or null when the message has no text or HTML parts. */
    fun render(message: Message): String? {
        val viewables = ArrayList<Viewable>()
        MessageExtractor.findViewablesAndAttachments(message, viewables, ArrayList<Part>())
        if (viewables.isEmpty()) return null
        return extractor.extractTextFromViewables(viewables).html?.let { InlineImages.inline(it, message) }
    }
}
