@file:Suppress("FunctionNaming")

package net.thunderbird.feature.mail.message.composer.ui

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import kotlin.test.Test
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.feature.mail.message.composer.response.UserInputEmailAddressParser

class UserInputRecipientTokenizerTest {
    private val tokenizer = UserInputRecipientTokenizer(UserInputEmailAddressParser(TestLogger()))

    @Test
    fun `names and plain addresses become valid chips`() {
        val chips = tokenizer.tokenize("Jane Doe <jane@example.org>, bob@example.org")

        assertThat(chips.map { it.address }).containsExactly("jane@example.org", "bob@example.org")
        assertThat(chips.all { it.valid }).isTrue()
    }

    @Test
    fun `an entry without a domain is an invalid chip`() {
        val chips = tokenizer.tokenize("jane@example.org; nobody")

        assertThat(chips.map { it.valid }).containsExactly(true, false)
    }

    @Test
    fun `non ascii addresses are invalid`() {
        val chips = tokenizer.tokenize("jöhn@example.org")

        assertThat(chips.single().valid).isFalse()
    }

    @Test
    fun `duplicate addresses collapse regardless of case`() {
        val chips = tokenizer.tokenize("jane@example.org, JANE@example.org")

        assertThat(chips.size).isEqualTo(1)
    }

    @Test
    fun `removing a chip rewrites the field text and validity needs a valid to`() {
        val chips = tokenizer.tokenize("a@example.org, b@example.org")

        assertThat(removeChip(chips, 0)).isEqualTo("b@example.org")
        assertThat(recipientsAreValid(chips, emptyList(), emptyList())).isTrue()
        assertThat(recipientsAreValid(emptyList(), chips, emptyList())).isFalse()
    }
}
