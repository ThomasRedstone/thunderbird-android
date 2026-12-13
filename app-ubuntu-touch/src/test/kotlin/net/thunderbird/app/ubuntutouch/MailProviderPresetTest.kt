package net.thunderbird.app.ubuntutouch

import androidx.compose.ui.text.input.TextFieldValue
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isSameInstanceAs
import com.fsck.k9.mail.ConnectionSecurity
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Test

class MailProviderPresetTest {
    private val blank = AccountSetupState(emptyList(), editing = true)

    @Test
    fun `gmail preset fills direct TLS servers and uses the address as username`() {
        val state = blank
            .changeField(AccountField.NAME, TextFieldValue("Mail"))
            .changeField(AccountField.ADDRESS, TextFieldValue("user@example.test"))
            .copy(imapStartTls = true, smtpStartTls = true)
            .applyPreset(MailProviderPreset.GMAIL)

        val account = state.account(null)
        assertThat(account.incoming.host).isEqualTo("imap.gmail.com")
        assertThat(account.incoming.port).isEqualTo(993)
        assertThat(account.incoming.connectionSecurity).isEqualTo(ConnectionSecurity.SSL_TLS_REQUIRED)
        assertThat(account.incoming.username).isEqualTo("user@example.test")
        assertThat(account.outgoing.host).isEqualTo("smtp.gmail.com")
        assertThat(account.outgoing.port).isEqualTo(465)
        assertThat(account.outgoing.connectionSecurity).isEqualTo(ConnectionSecurity.SSL_TLS_REQUIRED)
        assertThat(account.outgoing.username).isEqualTo("user@example.test")
        assertThat(state.imapStartTls).isFalse()
    }

    @Test
    fun `zoho region picks the matching hosts`() {
        val eu = blank.applyPreset(MailProviderPreset.ZOHO_EU)
        val com = blank.applyPreset(MailProviderPreset.ZOHO_COM)

        assertThat(eu.text(AccountField.IMAP_HOST)).isEqualTo("imap.zoho.eu")
        assertThat(eu.text(AccountField.SMTP_HOST)).isEqualTo("smtp.zoho.eu")
        assertThat(com.text(AccountField.IMAP_HOST)).isEqualTo("imap.zoho.com")
        assertThat(com.text(AccountField.SMTP_HOST)).isEqualTo("smtp.zoho.com")
    }

    @Test
    fun `address typed after the preset updates usernames that still follow it`() {
        val state = blank.applyPreset(MailProviderPreset.GMAIL)
            .changeField(AccountField.SMTP_USER, TextFieldValue("custom"))
            .changeField(AccountField.ADDRESS, TextFieldValue("user@example.test"))

        assertThat(state.text(AccountField.IMAP_USER)).isEqualTo("user@example.test")
        assertThat(state.text(AccountField.SMTP_USER)).isEqualTo("custom")
    }

    @Test
    fun `presets do not apply while editing a saved account or after choosing browser sign-in`() {
        val editing = blank.copy(editingId = AccountIdFactory.create())
        assertThat(editing.applyPreset(MailProviderPreset.GMAIL)).isSameInstanceAs(editing)

        val oauth = blank.copy(providerId = "provider")
        assertThat(oauth.applyPreset(MailProviderPreset.GMAIL)).isSameInstanceAs(oauth)
    }

    @Test
    fun `choosing browser sign-in clears the preset`() {
        val state = blank.copy(providers = listOf(OAuthProviderChoice("provider", "Provider")))
            .applyPreset(MailProviderPreset.ZOHO_EU)
            .selectProvider("provider")

        assertThat(state.preset).isNull()
    }

    @Test
    fun `spaced app passwords are saved without whitespace for preset servers only`() {
        val gmail = blank.applyPreset(MailProviderPreset.GMAIL)
            .changeField(AccountField.IMAP_PASSWORD, TextFieldValue(" abcd efgh\tijkl mnop "))
            .changeField(AccountField.SMTP_HOST, TextFieldValue("mail.example.test"))
            .changeField(AccountField.SMTP_PASSWORD, TextFieldValue("pass with spaces"))

        assertThat(gmail.password(AccountField.IMAP_PASSWORD)).isEqualTo("abcdefghijklmnop")
        assertThat(gmail.password(AccountField.SMTP_PASSWORD)).isEqualTo("pass with spaces")
    }

    @Test
    fun `a saved gmail account being edited also strips a pasted spaced password`() {
        val editing = blank.copy(editingId = AccountIdFactory.create())
            .changeField(AccountField.SMTP_HOST, TextFieldValue("SMTP.Gmail.com "))
            .changeField(AccountField.SMTP_PASSWORD, TextFieldValue("abcd efgh ijkl mnop"))

        assertThat(editing.password(AccountField.SMTP_PASSWORD)).isEqualTo("abcdefghijklmnop")
    }
}
