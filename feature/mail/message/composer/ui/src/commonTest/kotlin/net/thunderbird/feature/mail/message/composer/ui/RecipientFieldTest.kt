@file:Suppress("FunctionNaming")

package net.thunderbird.feature.mail.message.composer.ui

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import assertk.assertThat
import assertk.assertions.isEqualTo
import com.fsck.k9.message.QuotedTextMode
import kotlin.test.Test

class RecipientFieldTest {
    @Test
    fun `the entry being typed is not committed until a separator`() {
        assertThat(splitRecipientText("a@example.org")).isEqualTo(RecipientTextSplit("", "a@example.org"))
        assertThat(splitRecipientText("a@example.org, b@ex"))
            .isEqualTo(RecipientTextSplit("a@example.org, ", "b@ex"))
        assertThat(splitRecipientText("a@example.org; ")).isEqualTo(RecipientTextSplit("a@example.org; ", ""))
    }

    @Test
    fun `separators inside quotes or angle brackets do not commit`() {
        assertThat(splitRecipientText("\"Doe, Jane\" <j@example.org>"))
            .isEqualTo(RecipientTextSplit("", "\"Doe, Jane\" <j@example.org>"))
        assertThat(splitRecipientText("x@example.org, \"Doe, Ja"))
            .isEqualTo(RecipientTextSplit("x@example.org, ", "\"Doe, Ja"))
    }

    @Test
    fun `pending edits map back into the whole value`() {
        val whole = TextFieldValue("a@example.org, b@e", TextRange(18))
        val pending = pendingValue(whole)
        assertThat(pending.text).isEqualTo("b@e")
        assertThat(pending.selection).isEqualTo(TextRange(3))

        val edited = withEditedPending(whole, TextFieldValue("b@example.org,", TextRange(14)))
        assertThat(edited.text).isEqualTo("a@example.org, b@example.org,")
        assertThat(edited.selection).isEqualTo(TextRange(29))
    }

    @Test
    fun `the composing region survives the round trip so the next preedit replaces it`() {
        val whole = TextFieldValue("a@example.org, tho", TextRange(18), composition = TextRange(15, 18))
        val pending = pendingValue(whole)
        assertThat(pending.composition).isEqualTo(TextRange(0, 3))

        val edited =
            withEditedPending(
                whole,
                pending.copy(text = "thom", selection = TextRange(4), composition = TextRange(0, 4)),
            )
        assertThat(edited.text).isEqualTo("a@example.org, thom")
        assertThat(edited.composition).isEqualTo(TextRange(15, 19))
    }

    @Test
    fun `removing a chip keeps the others and the pending entry`() {
        val tokenizer = RecipientTokenizer { text ->
            text.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }.map { RecipientChip(it, it, true) }
        }
        val text = "a@x, b@x, c@"
        val chips = committedChips(text, tokenizer)
        assertThat(chips.map { it.address }).isEqualTo(listOf("a@x", "b@x"))
        assertThat(removeCommittedChip(text, chips, 0)).isEqualTo("b@x, c@")
        assertThat(removeCommittedChip("a@x, ", committedChips("a@x, ", tokenizer), 0)).isEqualTo("")
    }

    @Test
    fun `a forward quote is found by its header separator`() {
        val separator = "-------- Original Message --------"
        val body = "See below.\n\n$separator\nFrom: Jane\nSubject: Hi\n\nHello"
        val split = splitQuotedText(body, separator)

        assertThat(split?.reply).isEqualTo("See below.\n\n")
        assertThat(initialQuotedTextMode(body, separator)).isEqualTo(QuotedTextMode.SHOW)
        assertThat(initialQuotedTextMode(body)).isEqualTo(QuotedTextMode.NONE)
        assertThat(visibleBody(body, QuotedTextMode.HIDE, separator)).isEqualTo("See below.\n\n")
        assertThat(withEditedBody(body, QuotedTextMode.HIDE, "New.\n\n", separator))
            .isEqualTo("New.\n\n$separator\nFrom: Jane\nSubject: Hi\n\nHello")
    }
}
