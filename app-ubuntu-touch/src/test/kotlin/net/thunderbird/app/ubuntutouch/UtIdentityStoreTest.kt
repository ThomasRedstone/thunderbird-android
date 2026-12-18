package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNull
import assertk.assertions.isTrue
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.util.UUID
import net.thunderbird.core.android.account.Identity
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UtIdentityStoreTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `first read seeds the default identity from the account and the legacy signature`() {
        val path = directory.root.toPath().resolve("mail.sqlite")
        val first = account()
        val second = account()
        val plain = account()
        MailDatabase(path).use { database ->
            val accounts = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
            listOf(first, second, plain).forEach {
                accounts.createWithPasswords(it, AccountPasswords("fixture", "fixture"))
            }
            val legacy = "INSERT INTO signatures(account,text,enabled,replies,forwards) VALUES(?,?,?,?,?)"
            database.execute(legacy, first.id.toString(), "Fixture λ\nSecond line", 1, 0, 0)
            database.execute(legacy, second.id.toString(), "Kept but off", 0, 1, 1)
            val testSubject = UtIdentityStore(database)

            val migrated = testSubject.list(first).single().identity
            assertThat(migrated).isEqualTo(
                Identity(
                    name = "Fixture",
                    email = "fixture@example.invalid",
                    signature = "Fixture λ\nSecond line",
                    signatureUse = true,
                ),
            )
            assertThat(testSubject.list(second).single().identity.signatureUse).isFalse()
            assertThat(testSubject.list(second).single().identity.signature).isEqualTo("Kept but off")
            assertThat(testSubject.list(plain).single().identity.signature).isNull()
            // The legacy row is only read: rewriting it later changes nothing.
            database.execute("UPDATE signatures SET text='Changed' WHERE account=?", first.id.toString())
            assertThat(testSubject.list(first).single().identity.signature).isEqualTo("Fixture λ\nSecond line")
        }
    }

    @Test
    fun `identities persist in order across reopen and removal of the account cascades`() {
        val path = directory.root.toPath().resolve("mail.sqlite")
        val account = account()
        val secrets = FakeCredentialStore()
        var ids = emptyList<String>()
        MailDatabase(path).use { database ->
            UtAccountManager(AccountSettingsStorage(database), secrets)
                .createWithPasswords(account, AccountPasswords("fixture", "fixture"))
            val testSubject = UtIdentityStore(database)
            val default = testSubject.list(account).single()
            val work = StoredIdentity(
                "work",
                Identity(
                    "Work",
                    "Fixture Work",
                    "work@example.invalid",
                    "Regards",
                    true,
                    false,
                    "reply@example.invalid",
                ),
            )
            testSubject.save(account, listOf(work, default))
            ids = listOf("work", default.id)
        }
        MailDatabase(path).use { database ->
            val testSubject = UtIdentityStore(database)
            val reread = testSubject.list(account)
            assertThat(reread.map { it.id }).isEqualTo(ids)
            assertThat(reread.first().identity.replyTo).isEqualTo("reply@example.invalid")
            assertThat(reread.first().identity.signatureUse).isTrue()
            UtAccountManager(AccountSettingsStorage(database), secrets).delete(account.id)
            assertThat(database.query("SELECT count(*) FROM account_identities") { getLong(0) }.single())
                .isEqualTo(0L)
        }
    }

    @Test
    fun `a draft remembers its identity through reordering and falls back to the default when it is removed`() {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val account = account()
            UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
                .createWithPasswords(account, AccountPasswords("fixture", "fixture"))
            val testSubject = UtIdentityStore(database)
            val default = testSubject.list(account).single()
            val other = StoredIdentity("other", Identity(name = "Other", email = "other@example.invalid"))
            testSubject.save(account, listOf(default, other))
            val draft = OutgoingMailStore(database).create(account.id)

            assertThat(testSubject.forDraft(account, draft.id)).isEqualTo(default)
            testSubject.pick(draft.id, other)
            testSubject.save(account, listOf(other, default))
            assertThat(testSubject.forDraft(account, draft.id)).isEqualTo(other)
            testSubject.save(account, listOf(default))
            assertThat(testSubject.forDraft(account, draft.id)).isEqualTo(default)
            assertThat(testSubject.forDraft(account, draft.id)).isNotEqualTo(other)
            assertThat(runCatching { testSubject.save(account, emptyList()) }.isFailure).isTrue()
        }
    }

    @Test
    fun `schema ten upgrade keeps the drafts and the identity side tables stay out of the schema version`() {
        val path = directory.root.toPath().resolve("mail.sqlite")
        val account = account()
        var draftId = ""
        MailDatabase(path).use { database ->
            UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
                .createWithPasswords(account, AccountPasswords("fixture", "fixture"))
            draftId = OutgoingMailStore(database).create(account.id, ResponseSeed(body = "Existing draft")).id
            database.execute("DROP TABLE signatures")
            database.execute("PRAGMA user_version=10")
        }
        MailDatabase(path).use { database ->
            UtIdentityStore(database).list(account)
            assertThat(database.query("PRAGMA user_version") { getLong(0) }.single()).isEqualTo(22L)
            assertThat(OutgoingMailStore(database).get(account.id, draftId).body).isEqualTo("Existing draft")
            assertThat(MailSignatureStore(database).read(account.id)).isEqualTo(MailSignature())
            assertThat(database.query("PRAGMA quick_check") { getText(0) }.single()).isEqualTo("ok")
        }
    }

    private fun account() = UtMailAccount(
        AccountIdFactory.create(),
        "Fixture",
        "fixture@example.invalid",
        server("imap", 993),
        server("smtp", 465),
        UUID.randomUUID().toString(),
    )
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
