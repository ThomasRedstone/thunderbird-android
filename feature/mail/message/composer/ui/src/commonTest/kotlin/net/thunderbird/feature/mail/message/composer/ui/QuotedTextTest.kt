@file:Suppress("FunctionNaming")

package net.thunderbird.feature.mail.message.composer.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import com.fsck.k9.message.QuotedTextMode
import kotlin.test.Test

class QuotedTextTest {
    private val reply = "Thanks, see below.\n\nOn Mon, Jane wrote:\n> Hello\n> there\n"

    @Test
    fun `splits the attribution and quote from what the user wrote`() {
        val split = splitQuotedText(reply)

        assertThat(split?.reply).isEqualTo("Thanks, see below.\n\n")
        assertThat(split?.quote).isEqualTo("On Mon, Jane wrote:\n> Hello\n> there\n")
    }

    @Test
    fun `a body without a trailing quote has no split`() {
        assertThat(splitQuotedText("Just a note")).isNull()
        assertThat(splitQuotedText("> quoted\nand then my own text")).isNull()
    }

    @Test
    fun `hiding the quote edits only the user text and keeps the quote`() {
        assertThat(visibleBody(reply, QuotedTextMode.HIDE)).isEqualTo("Thanks, see below.\n\n")
        assertThat(visibleBody(reply, QuotedTextMode.SHOW)).isEqualTo(reply)

        val edited = withEditedBody(reply, QuotedTextMode.HIDE, "Thanks!\n\n")

        assertThat(edited).isEqualTo("Thanks!\n\nOn Mon, Jane wrote:\n> Hello\n> there\n")
    }

    @Test
    fun `toggle flips show and hide and leaves none alone`() {
        assertThat(QuotedTextMode.SHOW.toggled()).isEqualTo(QuotedTextMode.HIDE)
        assertThat(QuotedTextMode.HIDE.toggled()).isEqualTo(QuotedTextMode.SHOW)
        assertThat(QuotedTextMode.NONE.toggled()).isEqualTo(QuotedTextMode.NONE)
        assertThat(initialQuotedTextMode(reply)).isEqualTo(QuotedTextMode.SHOW)
        assertThat(initialQuotedTextMode("new message")).isEqualTo(QuotedTextMode.NONE)
    }
}
