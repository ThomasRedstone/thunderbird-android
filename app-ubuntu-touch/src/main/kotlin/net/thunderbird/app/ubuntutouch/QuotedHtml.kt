package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.Message
import com.fsck.k9.message.html.HtmlConverter
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.android.account.QuoteStyle
import net.thunderbird.feature.mail.message.composer.response.HtmlQuoteCreator
import net.thunderbird.feature.mail.message.composer.response.InsertableHtmlContent
import net.thunderbird.feature.mail.message.composer.response.InsertableHtmlContent.InsertionLocation
import net.thunderbird.feature.mail.message.composer.response.QuoteDateFormatter
import net.thunderbird.feature.mail.message.composer.response.TextQuoteCreator

/**
 * The original message's HTML as `HtmlQuoteCreator` quoted it (header line, blockquote), kept next to a draft whose
 * composer edits plain text only. [textQuote] is the quote as the plain-text body holds it, which tells where the
 * user's own text ends and the quote begins.
 */
internal data class QuotedHtml(
    val content: String,
    val headerPoint: Int,
    val footerPoint: Int,
    val replyAfterQuote: Boolean,
    val textQuote: String,
) {
    override fun toString(): String = "QuotedHtml(redacted)"

    /** The user's text of [body], or null once the quote in it was edited or removed (the HTML would be stale). */
    fun userText(body: String): String? {
        val text = body.replace("\r\n", "\n")
        val quote = textQuote.trim('\n')
        return if (replyAfterQuote) {
            text.trimStart('\n').takeIf { it.startsWith(quote) }?.removePrefix(quote)?.trim('\n')
        } else {
            text.trimEnd('\n').takeIf { it.endsWith(quote) }?.removeSuffix(quote)?.trim('\n')
        }
    }

    /**
     * The HTML body as Thunderbird's `TextBodyBuilder.buildTextHtml` assembles it for a quoted message: the user's text
     * escaped into an [InsertableHtmlContent] before or after the quote, a signature where `TextBodyBuilder` puts it,
     * and the separators only when sending.
     */
    fun build(body: String, signature: String?, signatureBeforeQuote: Boolean, sending: Boolean): String? {
        val user = userText(body) ?: return null
        val insertable = InsertableHtmlContent()
        insertable.setQuotedContent(StringBuilder(content))
        insertable.setHeaderInsertionPoint(headerPoint)
        insertable.setFooterInsertionPoint(footerPoint)
        var text = HtmlConverter.textToHtmlFragment(user)
        val signatureHtml = signature?.let { HtmlConverter.textToHtmlFragment(it) }.orEmpty()
        if (signatureHtml.isNotEmpty() && (replyAfterQuote || signatureBeforeQuote)) text += signatureHtml
        if (replyAfterQuote) {
            insertable.setInsertionLocation(InsertionLocation.AFTER_QUOTE)
            if (sending) text = "<br clear=\"all\">$text"
        } else {
            insertable.setInsertionLocation(InsertionLocation.BEFORE_QUOTE)
            if (sending) text += "<br><br>"
        }
        if (signatureHtml.isNotEmpty() && !(replyAfterQuote || signatureBeforeQuote)) {
            insertable.insertIntoQuotedFooter(signatureHtml)
        }
        insertable.setUserContent(text)
        return insertable.toString()
    }

    companion object {
        /**
         * The original's HTML quoted by Thunderbird's `HtmlQuoteCreator` in the style the plain text is quoted in (a
         * forward always uses the header style), with [text] quoted by `TextQuoteCreator` to match.
         */
        fun quote(
            message: Message,
            html: String,
            text: String,
            legacy: LegacyAccount,
            forward: Boolean,
            formatter: QuoteDateFormatter,
            logger: Logger,
        ): QuotedHtml {
            val style = if (forward) QuoteStyle.HEADER else legacy.quoteStyle
            val insertable = HtmlQuoteCreator(formatter, UtQuoteResources, logger)
                .quoteOriginalHtmlMessage(message, html, style)
            val textQuote = TextQuoteCreator(formatter, UtQuoteResources)
                .quoteOriginalTextMessage(message, text, style, legacy.quotePrefix ?: "> ")
            return of(insertable, !forward && style == QuoteStyle.PREFIX && legacy.isReplyAfterQuote, textQuote)
        }

        fun of(insertable: InsertableHtmlContent, replyAfterQuote: Boolean, textQuote: String): QuotedHtml {
            insertable.setInsertionLocation(InsertionLocation.BEFORE_QUOTE)
            return QuotedHtml(
                insertable.getQuotedContent(),
                insertable.getInsertionPoint(),
                insertable.getFooterInsertionPoint(),
                replyAfterQuote,
                textQuote.replace("\r\n", "\n"),
            )
        }
    }
}
