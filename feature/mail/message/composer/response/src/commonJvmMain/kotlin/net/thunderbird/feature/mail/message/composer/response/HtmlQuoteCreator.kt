package net.thunderbird.feature.mail.message.composer.response

import com.fsck.k9.mail.Address
import com.fsck.k9.mail.Message
import com.fsck.k9.mail.Message.RecipientType
import com.fsck.k9.message.html.HTMLTag
import com.fsck.k9.message.html.HtmlConverter
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.android.account.QuoteStyle

/**
 * Adds quoting markup to an HTML message. Collaborators are passed in so the code needs no DI.
 */
@Suppress("TooManyFunctions")
public class HtmlQuoteCreator(
    private val quoteDateFormatter: QuoteDateFormatter,
    private val resourceProvider: QuoteResources,
    private val logger: Logger,
) {

    /**
     * Add quoting markup to a HTML message.
     *
     * @param originalMessage Metadata for message being quoted.
     * @param messageBody Text of the message to be quoted.
     * @param quoteStyle Style of quoting.
     * @return Modified insertable message.
     */
    public fun quoteOriginalHtmlMessage(
        originalMessage: Message,
        messageBody: String?,
        quoteStyle: QuoteStyle,
    ): InsertableHtmlContent {
        val insertable = findInsertionPoints(messageBody)

        val sentDate = originalMessage.sentDate?.let { quoteDateFormatter.format(it) }.orEmpty()
        val fromAddress = Address.toString(originalMessage.from)
        when (quoteStyle) {
            QuoteStyle.PREFIX -> {
                val replyHeader = if (sentDate.isNotEmpty()) {
                    resourceProvider.replyHeader(fromAddress, sentDate)
                } else {
                    resourceProvider.replyHeader(fromAddress)
                }
                val header = buildString {
                    append("<div class=\"gmail_quote\">")
                    append(HtmlConverter.textToHtmlFragment(replyHeader))
                    append(
                        "<blockquote class=\"gmail_quote\" " +
                            "style=\"margin: 0pt 0pt 0pt 0.8ex; border-left: 1px solid rgb(204, 204, 204); " +
                            "padding-left: 1ex;\">\r\n",
                    )
                }
                insertable.insertIntoQuotedHeader(header)
                insertable.insertIntoQuotedFooter("</blockquote></div>")
            }

            QuoteStyle.HEADER -> insertable.insertIntoQuotedHeader(
                buildHeaderBlock(originalMessage, fromAddress, sentDate),
            )
        }

        return insertable
    }

    private fun buildHeaderBlock(originalMessage: Message, fromAddress: String, sentDate: String): String {
        val span = HTMLTag.SPAN // Fixes #9236
        return buildString {
            append("<div style='font-size:10.0pt;font-family:\"Tahoma\",\"sans-serif\";padding:3.0pt 0in 0in 0in'>\r\n")
            // This gets converted into a horizontal line during html to text conversion.
            append("<hr style='border:none;border-top:solid #E1E1E1 1.0pt'>\r\n")
            if (originalMessage.from != null && fromAddress.isNotEmpty()) {
                append("<b>").append(resourceProvider.messageHeaderFrom()).append("</b> ")
                    .append(HtmlConverter.textToHtmlFragment(fromAddress, span))
                    .append("<br>\r\n")
            }
            if (sentDate.isNotEmpty()) {
                append("<b>").append(resourceProvider.messageHeaderDate()).append("</b> ")
                    .append(sentDate)
                    .append("<br>\r\n")
            }
            val to = originalMessage.getRecipients(RecipientType.TO)
            if (to != null && to.isNotEmpty()) {
                append("<b>").append(resourceProvider.messageHeaderTo()).append("</b> ")
                    .append(HtmlConverter.textToHtmlFragment(Address.toString(to), span))
                    .append("<br>\r\n")
            }
            val cc = originalMessage.getRecipients(RecipientType.CC)
            if (cc != null && cc.isNotEmpty()) {
                append("<b>").append(resourceProvider.messageHeaderCc()).append("</b> ")
                    .append(HtmlConverter.textToHtmlFragment(Address.toString(cc), span))
                    .append("<br>\r\n")
            }
            originalMessage.subject?.let { subject ->
                append("<b>").append(resourceProvider.messageHeaderSubject()).append("</b> ")
                    .append(HtmlConverter.textToHtmlFragment(subject, span))
                    .append("<br>\r\n")
            }
            append("</div>\r\n")
            append("<br>\r\n")
        }
    }

    /**
     * Find the start and end positions of the HTML in the string. This should be the very top
     * and bottom of the displayable message. It returns an [InsertableHtmlContent], which
     * contains both the insertion points and potentially modified HTML. The modified HTML should be
     * used in place of the HTML in the original message.
     *
     * This method loosely mimics the HTML forward/reply behavior of BlackBerry OS 4.5/BIS 2.5,
     * which in turn mimics Outlook 2003 (as best I can tell).
     */
    @Suppress("LongMethod")
    private fun findInsertionPoints(content: String?): InsertableHtmlContent {
        val insertable = InsertableHtmlContent()

        // If there is no content, don't bother doing any of the regex dancing.
        if (content.isNullOrEmpty()) return insertable

        val htmlMatcher = FIND_INSERTION_POINT_HTML.matcher(content)
        val hasHtmlTag = htmlMatcher.matches()
        val headMatcher = FIND_INSERTION_POINT_HEAD.matcher(content)
        val hasHeadTag = headMatcher.matches()
        val bodyMatcher = FIND_INSERTION_POINT_BODY.matcher(content)
        val hasBodyTag = bodyMatcher.matches()

        logger.debug(TAG, null) { "Open: hasHtmlTag:$hasHtmlTag hasHeadTag:$hasHeadTag hasBodyTag:$hasBodyTag" }

        when {
            // This is the ideal case -- there's a BODY tag and we insert ourselves just after it.
            hasBodyTag -> {
                insertable.setQuotedContent(StringBuilder(content))
                insertable.setHeaderInsertionPoint(bodyMatcher.end(FIND_INSERTION_POINT_FIRST_GROUP))
            }

            // If BlackBerry sees a HEAD tag, it inserts right after that, so long as there is no BODY tag.
            hasHeadTag -> {
                insertable.setQuotedContent(StringBuilder(content))
                insertable.setHeaderInsertionPoint(headMatcher.end(FIND_INSERTION_POINT_FIRST_GROUP))
            }

            // In this case, it will add a HEAD, but no BODY.
            hasHtmlTag -> {
                val newContent = StringBuilder(content)
                val htmlEnd = htmlMatcher.end(FIND_INSERTION_POINT_FIRST_GROUP)
                newContent.insert(htmlEnd, FIND_INSERTION_POINT_HEAD_CONTENT)
                insertable.setQuotedContent(newContent)
                insertable.setHeaderInsertionPoint(htmlEnd + FIND_INSERTION_POINT_HEAD_CONTENT.length)
            }

            // A fragment of HTML (Yahoo! and Gmail both do this). Add HTML and HEAD, but not BODY.
            else -> {
                val newContent = StringBuilder(content)
                newContent.insert(FIND_INSERTION_POINT_START_OF_STRING, FIND_INSERTION_POINT_HEAD_CONTENT)
                newContent.insert(FIND_INSERTION_POINT_START_OF_STRING, FIND_INSERTION_POINT_HTML_CONTENT)
                newContent.append(FIND_INSERTION_POINT_HTML_END_CONTENT)
                insertable.setQuotedContent(newContent)
                insertable.setHeaderInsertionPoint(
                    FIND_INSERTION_POINT_HTML_CONTENT.length + FIND_INSERTION_POINT_HEAD_CONTENT.length,
                )
            }
        }

        // Search for closing tags. This has to happen after the opening tags, which may have modified the message.
        val quoted = insertable.getQuotedContent()
        val htmlEndMatcher = FIND_INSERTION_POINT_HTML_END.matcher(quoted)
        val hasHtmlEndTag = htmlEndMatcher.matches()
        val bodyEndMatcher = FIND_INSERTION_POINT_BODY_END.matcher(quoted)
        val hasBodyEndTag = bodyEndMatcher.matches()

        logger.debug(TAG, null) { "Close: hasHtmlEndTag:$hasHtmlEndTag hasBodyEndTag:$hasBodyEndTag" }

        when {
            hasBodyEndTag -> insertable.setFooterInsertionPoint(bodyEndMatcher.start(FIND_INSERTION_POINT_FIRST_GROUP))

            hasHtmlEndTag -> insertable.setFooterInsertionPoint(htmlEndMatcher.start(FIND_INSERTION_POINT_FIRST_GROUP))

            // A fragment of HTML: the footer goes at the end of the string.
            else -> insertable.setFooterInsertionPoint(quoted.length)
        }

        return insertable
    }

    private companion object {
        private const val TAG = "HtmlQuoteCreator"

        // Regular expressions to look for various HTML tags. This is no HTML::Parser, but hopefully it's good
        // enough for our purposes.
        private val FIND_INSERTION_POINT_HTML = Regex("(?si:.*?(<html(?:>|\\s+[^>]*>)).*)").toPattern()
        private val FIND_INSERTION_POINT_HEAD = Regex("(?si:.*?(<head(?:>|\\s+[^>]*>)).*)").toPattern()
        private val FIND_INSERTION_POINT_BODY = Regex("(?si:.*?(<body(?:>|\\s+[^>]*>)).*)").toPattern()
        private val FIND_INSERTION_POINT_HTML_END = Regex("(?si:.*(</html>).*?)").toPattern()
        private val FIND_INSERTION_POINT_BODY_END = Regex("(?si:.*(</body>).*?)").toPattern()

        // We capture the tag found in the above REs so that we can locate the *end* of that tag.
        private const val FIND_INSERTION_POINT_FIRST_GROUP = 1

        // TODO is it safe to assume utf-8 here?
        private const val FIND_INSERTION_POINT_HTML_CONTENT =
            "<!DOCTYPE html PUBLIC \"-//W3C//DTD HTML 4.0 Transitional//EN\">\r\n<html>"
        private const val FIND_INSERTION_POINT_HTML_END_CONTENT = "</html>"
        private const val FIND_INSERTION_POINT_HEAD_CONTENT =
            "<head><meta content=\"text/html; charset=utf-8\" http-equiv=\"Content-Type\"></head>"
        private const val FIND_INSERTION_POINT_START_OF_STRING = 0
    }
}
