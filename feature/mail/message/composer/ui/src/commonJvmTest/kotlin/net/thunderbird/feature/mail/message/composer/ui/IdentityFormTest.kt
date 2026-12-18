@file:Suppress("FunctionNaming")

package net.thunderbird.feature.mail.message.composer.ui

import androidx.compose.ui.text.input.TextFieldValue
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlin.test.Test
import net.thunderbird.core.android.account.Identity
import net.thunderbird.feature.mail.message.composer.response.IdentityInputError

class IdentityFormTest {
    @Test
    fun `an identity survives the form round trip and blank optionals become null`() {
        val identity = Identity("Work", "Ann", "ann@example.org", "Ann\nTeam", true, false, "t@example.org")
        assertThat(IdentityForm.of(identity).toIdentity()).isEqualTo(identity)

        val blank = IdentityForm.of(identity).copy(
            description = TextFieldValue(" "),
            replyTo = TextFieldValue(""),
            signature = TextFieldValue("  "),
        ).toIdentity(identity)
        assertThat(blank.description).isNull()
        assertThat(blank.replyTo).isNull()
        assertThat(blank.signature).isNull()
    }

    @Test
    fun `the form reports what Thunderbird refuses`() {
        val form = IdentityForm.of(Identity(email = "ann@example.org"))
        assertThat(form.error()).isNull()
        assertThat(form.with(IdentityFormField.EMAIL, TextFieldValue("nope")).error())
            .isEqualTo(IdentityInputError.INVALID_EMAIL)
        assertThat(form.with(IdentityFormField.REPLY_TO, TextFieldValue("nope")).error())
            .isEqualTo(IdentityInputError.INVALID_REPLY_TO)
    }

    @Test
    fun `list labels mark the default identity`() {
        assertThat(Identity(name = "Ann", email = "a@x.org", description = "Work").listLabel(0))
            .isEqualTo("Ann <a@x.org> (Work) · default")
        assertThat(Identity(email = "a@x.org").listLabel(1)).isEqualTo("a@x.org")
    }
}
