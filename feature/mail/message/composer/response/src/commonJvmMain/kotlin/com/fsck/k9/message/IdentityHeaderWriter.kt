package com.fsck.k9.message

import java.net.URLEncoder

private const val MAX_LINE_LENGTH = 72
private const val IDENTITY_HEADER_NAME = "X-K9mail-Identity"

/**
 * Writes the `X-K9mail-Identity` value of a draft in the form `IdentityHeaderBuilder` does (version 1: a query string
 * of [IdentityField] values, folded at 72 characters) without Android's `Uri`, so the drafts a JVM client saves reopen
 * with [IdentityHeaderParser]. Only the fields a plain-text draft has are written.
 */
public object IdentityHeaderWriter {
    public fun build(
        bodyLength: Int,
        name: String,
        email: String,
        quotedTextMode: QuotedTextMode = QuotedTextMode.SHOW,
        cursorPosition: Int = 0,
    ): String {
        val fields = listOf(
            IdentityField.LENGTH to bodyLength.toString(),
            IdentityField.OFFSET to "0",
            IdentityField.MESSAGE_FORMAT to "TEXT",
            IdentityField.NAME to name,
            IdentityField.EMAIL to email,
            IdentityField.CURSOR_POSITION to cursorPosition.toString(),
            IdentityField.QUOTED_TEXT_MODE to quotedTextMode.name,
        )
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
