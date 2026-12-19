package com.fsck.k9.message

import java.net.URLEncoder
import net.thunderbird.core.android.account.QuoteStyle

private const val MAX_LINE_LENGTH = 72
private const val IDENTITY_HEADER_NAME = "X-K9mail-Identity"

/** The message format a draft was saved in (Thunderbird's `SimpleMessageFormat`, which lives in an Android module). */
public enum class DraftMessageFormat { TEXT, HTML }

/**
 * Writes the `X-K9mail-Identity` value of a draft in the form `IdentityHeaderBuilder` does (version 1: a query string
 * of [IdentityField] values, in the builder's order, folded at 72 characters) without Android's `Uri`, so the drafts a
 * JVM client saves reopen with [IdentityHeaderParser] and [DraftIdentityHeader.parse].
 */
public object IdentityHeaderWriter {
    public fun build(
        bodyLength: Int,
        name: String,
        email: String,
        quotedTextMode: QuotedTextMode = QuotedTextMode.SHOW,
        cursorPosition: Int = 0,
        quoteStyle: QuoteStyle? = null,
        messageFormat: DraftMessageFormat = DraftMessageFormat.TEXT,
        signature: String? = null,
        signatureIsHtml: Boolean = false,
    ): String = build(
        DraftIdentityHeader(
            bodyLength = bodyLength,
            name = name,
            email = email,
            quotedTextMode = quotedTextMode,
            cursorPosition = cursorPosition,
            quoteStyle = quoteStyle,
            messageFormat = messageFormat,
            signature = signature,
            signatureIsHtml = signatureIsHtml,
        ),
    )

    public fun build(header: DraftIdentityHeader): String {
        // The builder's order: length, offset, quote style, format, signature (only when changed), identity, cursor.
        val fields = buildList {
            add(IdentityField.LENGTH to header.bodyLength.toString())
            add(IdentityField.OFFSET to "0")
            header.quoteStyle?.let { add(IdentityField.QUOTE_STYLE to it.name) }
            add(IdentityField.MESSAGE_FORMAT to header.messageFormat.name)
            header.signature?.let {
                add(IdentityField.SIGNATURE to it)
                add(IdentityField.SIGNATURE_IS_HTML to header.signatureIsHtml.toString())
            }
            add(IdentityField.NAME to header.name)
            add(IdentityField.EMAIL to header.email)
            add(IdentityField.CURSOR_POSITION to header.cursorPosition.toString())
            add(IdentityField.QUOTED_TEXT_MODE to header.quotedTextMode.name)
        }
        val query = fields.joinToString("&") { (field, value) -> "${field.value()}=${encode(value)}" }
        return fold(IdentityField.IDENTITY_VERSION_1 + query)
    }

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun fold(input: String): String {
        val endOfFirstLine = MAX_LINE_LENGTH - (IDENTITY_HEADER_NAME.length + 2)
        if (input.length <= endOfFirstLine) return input
        return buildString {
            append(input, 0, endOfFirstLine)
            var start = endOfFirstLine
            while (start < input.length) {
                append("\r\n ")
                val end = start + minOf(MAX_LINE_LENGTH - 1, input.length - start)
                append(input, start, end)
                start = end
            }
        }
    }
}
