package net.thunderbird.app.ubuntutouch

import com.fsck.k9.message.QuotedTextMode
import net.thunderbird.core.android.account.QuoteStyle

/**
 * What a reopened draft carries beyond the text the composer edits: the HTML part, the quote style, a signature the
 * draft held in place of the identity's, and the quoted-text mode. The composer is text-only, so the HTML part is not
 * shown; it is sent back unchanged for as long as the text is still the text it accompanied ([textAtOpen]).
 */
internal data class DraftExtras(
    val html: String? = null,
    val textAtOpen: String? = null,
    val quoteStyle: QuoteStyle? = null,
    val signature: String? = null,
    val signatureIsHtml: Boolean = false,
    val quotedTextMode: QuotedTextMode = QuotedTextMode.SHOW,
) {
    override fun toString(): String = "DraftExtras(redacted)"

    /** The HTML part to send with [body], or null once the text was edited (the HTML would then be stale). */
    fun htmlFor(body: String): String? = html?.takeIf { textAtOpen == body }
}

/** Side tables of a draft's [DraftExtras] and of its inline attachments' `Content-ID`s; created on first use. */
@Suppress("MagicNumber") // Column indexes of the one query that reads the row back.
internal class OutgoingDraftExtras(private val database: MailDatabase) {
    init {
        database.execute(
            """CREATE TABLE IF NOT EXISTS outgoing_draft_extras(
                outgoing TEXT PRIMARY KEY NOT NULL REFERENCES outgoing(id) ON DELETE CASCADE,
                html TEXT, text_at_open TEXT, quote_style TEXT, signature TEXT, signature_is_html INTEGER NOT NULL,
                quoted_text_mode TEXT NOT NULL)""",
        )
        database.execute(
            """CREATE TABLE IF NOT EXISTS outgoing_quoted_html(
                outgoing TEXT PRIMARY KEY NOT NULL REFERENCES outgoing(id) ON DELETE CASCADE,
                content TEXT NOT NULL, header_point INTEGER NOT NULL, footer_point INTEGER NOT NULL,
                reply_after_quote INTEGER NOT NULL, text_quote TEXT NOT NULL)""",
        )
        database.execute(
            """CREATE TABLE IF NOT EXISTS outgoing_read_receipt(
                outgoing TEXT PRIMARY KEY NOT NULL REFERENCES outgoing(id) ON DELETE CASCADE)""",
        )
        database.execute(
            """CREATE TABLE IF NOT EXISTS outgoing_attachment_inline(
                attachment TEXT PRIMARY KEY NOT NULL REFERENCES outgoing_attachments(id) ON DELETE CASCADE,
                content_id TEXT NOT NULL)""",
        )
    }

    fun put(outgoing: String, extras: DraftExtras) {
        database.execute(
            "INSERT OR REPLACE INTO outgoing_draft_extras" +
                "(outgoing,html,text_at_open,quote_style,signature,signature_is_html,quoted_text_mode) " +
                "VALUES(?,?,?,?,?,?,?)",
            outgoing,
            extras.html,
            extras.textAtOpen,
            extras.quoteStyle?.name,
            extras.signature,
            if (extras.signatureIsHtml) 1L else 0L,
            extras.quotedTextMode.name,
        )
    }

    fun get(outgoing: String): DraftExtras? = database.query(
        "SELECT html,text_at_open,quote_style,signature,signature_is_html,quoted_text_mode " +
            "FROM outgoing_draft_extras WHERE outgoing=?",
        outgoing,
    ) {
        DraftExtras(
            html = if (isNull(0)) null else getText(0),
            textAtOpen = if (isNull(1)) null else getText(1),
            quoteStyle = if (isNull(2)) null else QuoteStyle.entries.firstOrNull { it.name == getText(2) },
            signature = if (isNull(3)) null else getText(3),
            signatureIsHtml = getLong(4) != 0L,
            quotedTextMode = QuotedTextMode.entries.firstOrNull { it.name == getText(5) } ?: QuotedTextMode.SHOW,
        )
    }.firstOrNull()

    /** The original message's quoted HTML for a reply or forward draft, or null for a draft without one. */
    fun quotedHtml(outgoing: String): QuotedHtml? = database.query(
        "SELECT content,header_point,footer_point,reply_after_quote,text_quote FROM outgoing_quoted_html " +
            "WHERE outgoing=?",
        outgoing,
    ) { QuotedHtml(getText(0), getLong(1).toInt(), getLong(2).toInt(), getLong(3) != 0L, getText(4)) }.firstOrNull()

    fun dropQuotedHtml(outgoing: String) {
        database.execute("DELETE FROM outgoing_quoted_html WHERE outgoing=?", outgoing)
    }

    fun putQuotedHtml(outgoing: String, quoted: QuotedHtml) {
        database.execute(
            "INSERT OR REPLACE INTO outgoing_quoted_html" +
                "(outgoing,content,header_point,footer_point,reply_after_quote,text_quote) VALUES(?,?,?,?,?,?)",
            outgoing,
            quoted.content,
            quoted.headerPoint.toLong(),
            quoted.footerPoint.toLong(),
            if (quoted.replyAfterQuote) 1L else 0L,
            quoted.textQuote,
        )
    }

    /** Thunderbird's per-message "Read receipt" choice: whether sending adds `Disposition-Notification-To`. */
    fun readReceipt(outgoing: String): Boolean =
        database.query("SELECT 1 FROM outgoing_read_receipt WHERE outgoing=?", outgoing) { getLong(0) }.isNotEmpty()

    fun setReadReceipt(outgoing: String, requested: Boolean) {
        if (requested) {
            database.execute("INSERT OR IGNORE INTO outgoing_read_receipt(outgoing) VALUES(?)", outgoing)
        } else {
            database.execute("DELETE FROM outgoing_read_receipt WHERE outgoing=?", outgoing)
        }
    }

    fun markInline(attachment: String, contentId: String) {
        database.execute(
            "INSERT OR REPLACE INTO outgoing_attachment_inline(attachment,content_id) VALUES(?,?)",
            attachment,
            contentId,
        )
    }

    /** Attachment id to `Content-ID` for the inline parts of [outgoing]. */
    fun inline(outgoing: String): Map<String, String> = database.query(
        "SELECT i.attachment,i.content_id FROM outgoing_attachment_inline i " +
            "JOIN outgoing_attachments a ON a.id=i.attachment WHERE a.outgoing=?",
        outgoing,
    ) { getText(0) to getText(1) }.toMap()
}
