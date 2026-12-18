package net.thunderbird.feature.mail.message.composer.response

import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlin.test.Test

class InsertableHtmlContentTest {
    private fun content() = InsertableHtmlContent().apply {
        setQuotedContent(StringBuilder("<body>QUOTE</body>"))
        setHeaderInsertionPoint(HEADER_POINT)
        setFooterInsertionPoint(FOOTER_POINT)
        setUserContent("REPLY")
    }

    @Test
    fun topPostingInsertsAtHeaderPoint() {
        assertThat(content().toString()).isEqualTo("<body>REPLYQUOTE</body>")
    }

    @Test
    fun bottomPostingInsertsAtFooterPoint() {
        val c = content().apply { setInsertionLocation(InsertableHtmlContent.InsertionLocation.AFTER_QUOTE) }

        assertThat(c.toString()).isEqualTo("<body>QUOTEREPLY</body>")
    }

    @Test
    fun toStringDoesNotChangeQuotedContent() {
        val c = content()
        c.toString()

        assertThat(c.getQuotedContent()).isEqualTo("<body>QUOTE</body>")
    }

    @Test
    fun outOfRangeInsertionPointsAreClamped() {
        val c = content().apply {
            setHeaderInsertionPoint(QUOTED_LENGTH + 1)
            setFooterInsertionPoint(-1)
        }

        assertThat(c.getInsertionPoint()).isEqualTo(0)
        assertThat(c.getFooterInsertionPoint()).isEqualTo(QUOTED_LENGTH)
    }
}

private const val HEADER_POINT = 6
private const val FOOTER_POINT = 11
private const val QUOTED_LENGTH = 18
