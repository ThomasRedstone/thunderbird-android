package net.thunderbird.app.ubuntutouch.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.util.UUID
import net.thunderbird.app.ubuntutouch.AccountPasswords
import net.thunderbird.app.ubuntutouch.AccountSettingsStorage
import net.thunderbird.app.ubuntutouch.FakeCredentialStore
import net.thunderbird.app.ubuntutouch.MailDatabase
import net.thunderbird.app.ubuntutouch.MaliitTextEdit
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.app.ubuntutouch.UtIdentityStore
import net.thunderbird.app.ubuntutouch.UtMailAccount
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.message.composer.response.IdentityInputError
import net.thunderbird.feature.mail.message.composer.ui.IdentityFormField
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IdentitySettingsModelTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `a new identity is typed through the keyboard validated and saved`() = withModel { model, store, account ->
        model.add()
        model.focused = IdentityFormField.EMAIL
        model.keyboard(MaliitTextEdit.Commit("not an address"))
        assertThat(model.save()).isFalse()
        assertThat(model.error).isEqualTo(IdentityInputError.INVALID_EMAIL)
        assertThat(store.list(account).size).isEqualTo(1)

        model.change(model.form.with(IdentityFormField.EMAIL, androidx.compose.ui.text.input.TextFieldValue("")))
        model.keyboard(MaliitTextEdit.Commit("work@example.invalid"))
        model.focused = IdentityFormField.SIGNATURE
        model.keyboard(MaliitTextEdit.Commit("Line one"))
        model.keyboard(MaliitTextEdit.Enter)
        model.keyboard(MaliitTextEdit.Commit("Line two"))
        assertThat(model.save()).isTrue()

        val saved = store.list(account)
        assertThat(saved.size).isEqualTo(2)
        assertThat(saved[1].identity.email).isEqualTo("work@example.invalid")
        assertThat(saved[1].identity.signature).isEqualTo("Line one\nLine two")
        assertThat(model.editing).isNull()
    }

    @Test
    fun `reordering making default and removing persist and the last identity stays`() = withModel {
            model,
            store,
            account,
        ->
        model.add()
        model.focused = IdentityFormField.EMAIL
        model.keyboard(MaliitTextEdit.Commit("second@example.invalid"))
        model.save()
        val secondId = model.identities[1].id

        model.makeDefault(1)
        assertThat(store.list(account).first().id).isEqualTo(secondId)
        model.moveDown(0)
        assertThat(store.list(account).last().id).isEqualTo(secondId)
        model.remove(1)
        model.remove(0)
        assertThat(store.list(account).size).isEqualTo(1)
    }

    private fun withModel(block: (IdentitySettingsModel, UtIdentityStore, UtMailAccount) -> Unit) {
        val account = UtMailAccount(
            AccountIdFactory.create(),
            "Fixture",
            "fixture@example.invalid",
            server("imap", 993),
            server("smtp", 465),
            UUID.randomUUID().toString(),
        )
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
                .createWithPasswords(account, AccountPasswords("fixture", "fixture"))
            val store = UtIdentityStore(database)
            block(IdentitySettingsModel(store, account), store, account)
        }
    }

    private fun server(kind: String, port: Int) = ServerSettings(
        kind,
        "localhost",
        port,
        ConnectionSecurity.SSL_TLS_REQUIRED,
        AuthType.PLAIN,
        "fixture",
        null,
        null,
    )
}
