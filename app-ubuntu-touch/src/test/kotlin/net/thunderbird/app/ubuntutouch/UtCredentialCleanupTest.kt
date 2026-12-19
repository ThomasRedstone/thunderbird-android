package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.util.UUID
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The credential cleanup that settings' retry row drives, checked on the account manager. */
class UtCredentialCleanupTest {
    @get:Rule val directory = TemporaryFolder()
    private val path get() = directory.root.toPath().resolve("mail.sqlite")
    private lateinit var database: MailDatabase
    private lateinit var manager: UtAccountManager
    private val raw = FakeCredentialStore()

    @Before
    fun open() {
        database = MailDatabase(path)
        manager = UtAccountManager(AccountSettingsStorage(database), raw)
    }

    @After
    fun close() = database.close()

    @Test
    fun `reopened store discovers the journal and removes only the obsolete credential`() {
        val active = account()
        orphan()
        database.close()
        database = MailDatabase(path)
        manager = UtAccountManager(AccountSettingsStorage(database), raw)
        assertThat(manager.hasPendingCredentialCleanup()).isTrue()
        assertThat(manager.cleanupUnusedCredentials()).isTrue()
        assertThat(manager.hasPendingCredentialCleanup()).isFalse()
        assertThat(raw.values.keys).isEqualTo(setOf(active.credentialKey))
        assertThat(manager.passwords(active.id).incoming).isEqualTo("incoming")
    }

    @Test
    fun `a locked keyring leaves cleanup pending and retryable after unlock`() {
        val active = account()
        orphan()
        raw.locked = true
        assertThat(manager.cleanupUnusedCredentials()).isFalse()
        assertThat(manager.hasPendingCredentialCleanup()).isTrue()
        assertThat(raw.values.keys).isEqualTo(setOf(active.credentialKey, "orphan"))
        raw.locked = false
        assertThat(manager.cleanupUnusedCredentials()).isTrue()
        assertThat(manager.hasPendingCredentialCleanup()).isFalse()
        assertThat(raw.values.keys).isEqualTo(setOf(active.credentialKey))
    }

    @Test
    fun `a journal entry still used by an active account is never advertised or deleted`() {
        val active = account()
        AccountSettingsStorage(database).scheduleCredentialCleanup(active.credentialKey)
        assertThat(manager.hasPendingCredentialCleanup()).isFalse()
        manager.cleanupUnusedCredentials()
        assertThat(raw.values.keys).isEqualTo(setOf(active.credentialKey))
        assertThat(manager.passwords(active.id).outgoing).isEqualTo("outgoing")
    }

    @Test
    fun `a failed account insert leaves its credential pending and cleanup removes it`() {
        database.execute(
            "CREATE TRIGGER fail_insert BEFORE INSERT ON accounts BEGIN SELECT RAISE(ABORT,'fixture'); END",
        )
        runCatching { account() }
        assertThat(manager.hasPendingCredentialCleanup()).isTrue()
        assertThat(manager.cleanupUnusedCredentials()).isTrue()
        assertThat(raw.values.isEmpty()).isTrue()
        assertThat(manager.findAll().isEmpty()).isTrue()
    }

    private fun account(): UtMailAccount {
        val account = UtMailAccount(
            AccountIdFactory.create(),
            "Controlled",
            "fixture@example.invalid",
            server("imap", 993),
            server("smtp", 465),
            UUID.randomUUID().toString(),
        )
        manager.createWithPasswords(account, AccountPasswords("incoming", "outgoing"))
        return account
    }

    private fun server(type: String, port: Int) = ServerSettings(
        type,
        "$type.example.invalid",
        port,
        ConnectionSecurity.SSL_TLS_REQUIRED,
        AuthType.PLAIN,
        "fixture@example.invalid",
        null,
        null,
    )

    private fun orphan() {
        raw.write("orphan", byteArrayOf(1, 2, 3))
        AccountSettingsStorage(database).scheduleCredentialCleanup("orphan")
    }
}
