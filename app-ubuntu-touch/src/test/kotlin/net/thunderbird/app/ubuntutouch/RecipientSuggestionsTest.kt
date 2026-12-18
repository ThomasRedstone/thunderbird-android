package net.thunderbird.app.ubuntutouch

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import assertk.assertThat
import assertk.assertions.isEqualTo
import net.thunderbird.app.ubuntutouch.ui.applyRecipientSuggestion
import net.thunderbird.app.ubuntutouch.ui.recipientToken
import net.thunderbird.core.common.contact.ContactSuggestion
import org.junit.Test

class RecipientSuggestionsTest {
    private fun field(text: String, cursor: Int = text.length) = TextFieldValue(text, TextRange(cursor))

    @Test
    fun `token is the recipient being typed`() {
        assertThat(recipientToken(field("a@x.org, bo"))).isEqualTo("bo")
        assertThat(recipientToken(field("a@x.org; "))).isEqualTo("")
        assertThat(recipientToken(field("ali, bob", cursor = 3))).isEqualTo("ali")
    }

    @Test
    fun `picking replaces only the token and keeps earlier recipients`() {
        val picked = applyRecipientSuggestion(
            field("a@x.org, bo"),
            ContactSuggestion("Bob Brown", "bob@example.org"),
        )
        assertThat(picked.text).isEqualTo("a@x.org, Bob Brown <bob@example.org>, ")
        assertThat(picked.selection).isEqualTo(TextRange(picked.text.length))
    }

    @Test
    fun `names with specials are quoted and nameless contacts use the bare address`() {
        assertThat(applyRecipientSuggestion(field("o"), ContactSuggestion("O'Neil, Pat", "p@x.org")).text)
            .isEqualTo("\"O'Neil, Pat\" <p@x.org>, ")
        assertThat(applyRecipientSuggestion(field("n"), ContactSuggestion(null, "n@x.org")).text)
            .isEqualTo("n@x.org, ")
    }

    @Test
    fun `text after the cursor is kept`() {
        val picked = applyRecipientSuggestion(field("bo, c@x.org", cursor = 2), ContactSuggestion("Bob", "b@x.org"))
        assertThat(picked.text).isEqualTo("Bob <b@x.org>, c@x.org")
    }
}
