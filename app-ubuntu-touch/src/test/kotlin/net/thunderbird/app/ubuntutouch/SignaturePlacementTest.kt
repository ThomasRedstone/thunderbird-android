package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.util.UUID
import net.thunderbird.app.ubuntutouch.settings.UtAccountLegacySettings
import net.thunderbird.app.ubuntutouch.settings.UtAccountSyncSettings
import net.thunderbird.core.android.account.Identity
import net.thunderbird.core.android.account.QuoteStyle
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Where the identity's signature lands in the built message, by the account's quote settings. */
class SignaturePlacementTest {
    @get:Rule val directory = TemporaryFolder()

    private val identity = Identity(name = "Ann", email = "ann@example.invalid", signature = "Ann", signatureUse = true)
    private val reply = "Thanks\n\nOn Monday, Bob wrote:\n> Hi\n"

    @Test
    fun `by default the signature ends the message`() {
        assertThat(sentBody(reply) {}).isEqualTo("Thanks\n\nOn Monday, Bob wrote:\n> Hi\n\n--\nAnn")
    }

    @Test
    fun `with signature before the quote it goes between the reply and the quote`() {
        val body = sentBody(reply) { it["signatureBeforeQuotedText"] = "true" }
        assertThat(body).isEqualTo("Thanks\n\n--\nAnn\n\nOn Monday, Bob wrote:\n> Hi\n")
    }

    @Test
    fun `a reply written after the quote keeps the signature at the end`() {
        val quoted = "Bob wrote:\n> Hi\n\nThanks"
        val body = sentBody(quoted) {
            it["signatureBeforeQuotedText"] = "true"
            it["replyAfterQuote"] = "true"
            it["quoteStyle"] = QuoteStyle.PREFIX.name
        }
        assertThat(body).isEqualTo("Bob wrote:\n> Hi\n\nThanks\n\n--\nAnn")
    }

    private fun sentBody(text: String, settings: (MutableMap<String, String>) -> Unit): String {
        MailDatabase(directory.newFolder().toPath().resolve("mail.sqlite")).use { database ->
            val server =
                ServerSettings(
                    "imap",
                    "localhost",
                    993,
                    ConnectionSecurity.SSL_TLS_REQUIRED,
                    AuthType.PLAIN,
                    "u",
                    null,
                    null,
                )
            val account = UtMailAccount(
                AccountIdFactory.create(),
                "Fixture",
                "ann@example.invalid",
                server,
                server.copy(type = "smtp", port = 465),
                UUID.randomUUID().toString(),
            )
            UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
                .createWithPasswords(account, AccountPasswords("p", "p"))
            UtAccountLegacySettings(database, UtAccountSyncSettings(database))
            val values = mutableMapOf<String, String>().also(settings)
            values.forEach { (key, value) ->
                database.execute(
                    "INSERT INTO account_legacy_settings(account,key,value) VALUES(?,?,?)",
                    account.id.toString(),
                    key,
                    value,
                )
            }
            val store = OutgoingMailStore(database)
            val draft = store.create(account.id, ResponseSeed(to = "to@example.invalid", subject = "S", body = text))
            val message = store.build(account, draft.id, identity)
            return plainTextBody(message).orEmpty().replace("\r\n", "\n").lines().joinToString("\n") { it.trimEnd() }
        }
    }
}
