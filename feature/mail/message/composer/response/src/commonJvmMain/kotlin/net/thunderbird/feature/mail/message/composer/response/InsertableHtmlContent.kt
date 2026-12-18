package net.thunderbird.feature.mail.message.composer.response

import java.io.Serializable

/**
 * Represents an HTML document with an insertion point for placing a reply. The quoted
 * document may have been modified to make it suitable for insertion. The modified quoted
 * document should be used in place of the original document.
 *
 * Changes to the user-generated inserted content should be done with [setUserContent].
 */
@Suppress("TooManyFunctions")
public class InsertableHtmlContent : Serializable {
    // Default to a headerInsertionPoint at the beginning of the message.
    private var headerInsertionPoint = 0
    private var footerInsertionPoint = 0

    // Quoted message, if any. headerInsertionPoint refers to a position in this string.
    private var quotedContent = StringBuilder()

    // User content (typically their reply or comments on a forward)
    private var userContent = StringBuilder()

    // Where to insert the content. Default to top posting.
    private var insertionLocation = InsertionLocation.BEFORE_QUOTE

    /** Defines where user content should be inserted, either before or after quoted content. */
    public enum class InsertionLocation {
        BEFORE_QUOTE,
        AFTER_QUOTE,
    }

    public fun setHeaderInsertionPoint(headerInsertionPoint: Int) {
        this.headerInsertionPoint = if (headerInsertionPoint < 0 || headerInsertionPoint > quotedContent.length) {
            0
        } else {
            headerInsertionPoint
        }
    }

    public fun setFooterInsertionPoint(footerInsertionPoint: Int) {
        val len = quotedContent.length
        this.footerInsertionPoint = if (footerInsertionPoint < 0 || footerInsertionPoint > len) {
            len
        } else {
            footerInsertionPoint
        }
    }

    /** Get the quoted content. */
    public fun getQuotedContent(): String = quotedContent.toString()

    /** Set the quoted content. The insertion point should be set against this content. */
    public fun setQuotedContent(content: StringBuilder) {
        quotedContent = content
    }

    /**
     * Insert something into the quoted content header. This is typically used for inserting
     * reply/forward headers into the quoted content rather than inserting the user-generated reply content.
     *
     * Subsequent calls will prepend text onto any existing header and quoted content.
     */
    public fun insertIntoQuotedHeader(content: String) {
        quotedContent.insert(headerInsertionPoint, content)
        // Update the location of the footer insertion point.
        footerInsertionPoint += content.length
    }

    /**
     * Insert something into the quoted content footer. This is typically used for inserting closing
     * tags of reply/forward headers rather than inserting the user-generated reply content.
     *
     * Subsequent calls will append text onto any existing footer and quoted content.
     */
    public fun insertIntoQuotedFooter(content: String) {
        quotedContent.insert(footerInsertionPoint, content)
        // Update the location of the footer insertion point to the end of the inserted content.
        footerInsertionPoint += content.length
    }

    /** Set the inserted content, replacing anything currently in the inserted content buffer. */
    public fun setUserContent(content: String) {
        userContent = StringBuilder(content)
    }

    /** Configure where user content should be inserted, either before or after the quoted content. */
    public fun setInsertionLocation(insertionLocation: InsertionLocation) {
        this.insertionLocation = insertionLocation
    }

    /** Fetch the insertion point based upon the quote style. */
    public fun getInsertionPoint(): Int {
        return if (insertionLocation == InsertionLocation.BEFORE_QUOTE) headerInsertionPoint else footerInsertionPoint
    }

    /** Get the footer insertion point. */
    public fun getFooterInsertionPoint(): Int = footerInsertionPoint

    /** Build the composed string with the inserted and original content. */
    override fun toString(): String {
        val insertionPoint = getInsertionPoint()
        // Inserting and deleting was twice as fast as instantiating a new StringBuilder and
        // using substring() to build the new pieces.
        val result = quotedContent.insert(insertionPoint, userContent.toString()).toString()
        quotedContent.delete(insertionPoint, insertionPoint + userContent.length)
        return result
    }

    /** Return debugging information for this container. */
    public fun toDebugString(): String {
        return "InsertableHtmlContent{" +
            "headerInsertionPoint=" + headerInsertionPoint +
            ", footerInsertionPoint=" + footerInsertionPoint +
            ", insertionLocation=" + insertionLocation +
            ", quotedContent=" + quotedContent +
            ", userContent=" + userContent +
            ", compiledResult=" + toString() +
            '}'
    }

    private companion object {
        private const val serialVersionUID = 2397327034L
    }
}
