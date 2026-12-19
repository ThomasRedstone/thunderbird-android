@file:Suppress("FunctionNaming", "MagicNumber")

package com.fsck.k9.message

import assertk.assertThat
import assertk.assertions.isEqualTo
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.core.android.account.QuoteStyle
import org.junit.Test

class IdentityHeaderWriterTest {
    @Test
    fun `the parser reads back what the writer wrote`() {
        val value = IdentityHeaderWriter.build(bodyLength = 12, name = "Jane Doe", email = "jane+x@example.org")

        val parsed = IdentityHeaderParser.parse(value, TestLogger())

        assertThat(parsed[IdentityField.LENGTH]).isEqualTo("12")
        assertThat(parsed[IdentityField.NAME]).isEqualTo("Jane Doe")
        assertThat(parsed[IdentityField.EMAIL]).isEqualTo("jane+x@example.org")
        assertThat(parsed[IdentityField.QUOTED_TEXT_MODE]).isEqualTo("SHOW")
    }

    @Test
    fun `a long value is folded like Thunderbird folds it and still parses`() {
        val name = "N".repeat(200)

        val value = IdentityHeaderWriter.build(bodyLength = 1, name = name, email = "a@example.org")

        assertThat(value.contains("\r\n ")).isEqualTo(true)
        assertThat(value.split("\r\n").all { it.length <= 72 }).isEqualTo(true)
        assertThat(IdentityHeaderParser.parse(value, TestLogger())[IdentityField.NAME]).isEqualTo(name)
    }
}

class DraftIdentityHeaderTest {
    @Test
    fun `quote style, format and signature fields round trip through the writer and the reader`() {
        val written = DraftIdentityHeader(
            bodyLength = 42,
            name = "Jane Doe",
            email = "jane+x@example.org",
            quotedTextMode = QuotedTextMode.HIDE,
            cursorPosition = 7,
            quoteStyle = QuoteStyle.HEADER,
            messageFormat = DraftMessageFormat.HTML,
            signature = "-- \r\nJane & co <b>",
            signatureIsHtml = true,
        )

        val read = DraftIdentityHeader.parse(IdentityHeaderWriter.build(written), TestLogger())

        assertThat(read).isEqualTo(written)
    }

    @Test
    fun `a header without the new fields reads with their defaults`() {
        val read = DraftIdentityHeader.parse(IdentityHeaderWriter.build(3, "A", "a@example.org"), TestLogger())

        assertThat(read.quoteStyle).isEqualTo(null)
        assertThat(read.signature).isEqualTo(null)
        assertThat(read.messageFormat).isEqualTo(DraftMessageFormat.TEXT)
    }

    @Test
    fun `an unknown quote style is ignored as Thunderbird ignores it`() {
        val read = DraftIdentityHeader.parse("!l=1&qs=SIDEWAYS&q=BOGUS&f=PDF&e=a%40example.org", TestLogger())

        assertThat(read.quoteStyle).isEqualTo(null)
        assertThat(read.quotedTextMode).isEqualTo(QuotedTextMode.SHOW)
        assertThat(read.messageFormat).isEqualTo(DraftMessageFormat.TEXT)
    }

    @Test
    fun `fields are written in the order IdentityHeaderBuilder writes them`() {
        val value = IdentityHeaderWriter.build(
            DraftIdentityHeader(
                bodyLength = 1,
                name = "N",
                email = "e@example.org",
                quoteStyle = QuoteStyle.PREFIX,
                signature = "s",
            ),
        ).replace("\r\n ", "")

        val keys = value.removePrefix("!").split("&").map { it.substringBefore("=") }

        assertThat(keys).isEqualTo(listOf("l", "o", "qs", "f", "s", "sh", "n", "e", "p", "q"))
    }
}
