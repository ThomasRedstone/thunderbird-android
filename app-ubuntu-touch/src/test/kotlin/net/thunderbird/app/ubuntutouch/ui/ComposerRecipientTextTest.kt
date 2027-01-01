package net.thunderbird.app.ubuntutouch.ui

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import net.thunderbird.app.ubuntutouch.parseRecipientField
import org.junit.Test

class ComposerRecipientTextTest {
    @Test
    fun `saved recipients become finished entries`() {
        assertThat(committedRecipientText("Bob Smith <bob@example.invalid>"))
            .isEqualTo("Bob Smith <bob@example.invalid>, ")
        assertThat(committedRecipientText("a@example.invalid, b@example.invalid "))
            .isEqualTo("a@example.invalid, b@example.invalid, ")
    }

    @Test
    fun `text already finished or blank is unchanged`() {
        assertThat(committedRecipientText("")).isEqualTo("")
        assertThat(committedRecipientText("a@example.invalid, ")).isEqualTo("a@example.invalid, ")
        assertThat(committedRecipientText("\"Smith, Bob\" <bob@example.invalid>, "))
            .isEqualTo("\"Smith, Bob\" <bob@example.invalid>, ")
    }

    @Test
    fun `a quoted comma stays inside its entry`() {
        assertThat(committedRecipientText("\"Smith, Bob\" <bob@example.invalid>"))
            .isEqualTo("\"Smith, Bob\" <bob@example.invalid>, ")
    }

    @Test
    fun `the finished text still sends to the same addresses`() {
        val text = committedRecipientText("\"Smith, Bob\" <bob@example.invalid>, c@example.invalid")

        assertThat(parseRecipientField(text).map { it.address })
            .containsExactly("bob@example.invalid", "c@example.invalid")
    }
}
