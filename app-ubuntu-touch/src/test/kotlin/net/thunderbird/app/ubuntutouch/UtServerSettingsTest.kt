package net.thunderbird.app.ubuntutouch

import app.k9mail.feature.account.edit.AccountEditExternalContract.AccountUpdaterFailure
import app.k9mail.feature.account.edit.AccountEditExternalContract.AccountUpdaterResult
import app.k9mail.feature.account.server.validation.domain.usecase.ValidateServerSettings
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNull
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mail.oauth.AuthStateStorage
import com.fsck.k9.mail.server.ServerSettingsValidationResult
import com.fsck.k9.mail.ssl.TrustedSocketFactory
import com.fsck.k9.mail.store.imap.ImapServerSettingsValidator
import com.fsck.k9.mail.store.pop3.Pop3ServerSettingsValidator
import com.fsck.k9.mail.transport.smtp.SmtpServerSettingsValidator
import com.icegreen.greenmail.util.GreenMail
import com.icegreen.greenmail.util.ServerSetup
import java.util.UUID
import kotlinx.coroutines.runBlocking
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Manual setup and edit-server-settings against a real GreenMail server. The validator is Thunderbird's own
 * [ValidateServerSettings]; only the trust store and the account adapters are Ubuntu Touch code.
 */
class UtServerSettingsTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `manual setup settings validate against a trusted TLS server`() {
        withServer { server ->
            val result = validate(ControlledTlsFixture.trusted(), imap(server.imaps.port), "fixture-pass")
            assertThat(result).isEqualTo(ServerSettingsValidationResult.Success)
            val smtp = validate(ControlledTlsFixture.trusted(), smtp(server.smtps.port), "fixture-pass")
            assertThat(smtp).isEqualTo(ServerSettingsValidationResult.Success)
        }
    }

    @Test
    fun `wrong password is an authentication error that does not echo the password`() {
        withServer { server ->
            val result = validate(ControlledTlsFixture.trusted(), imap(server.imaps.port), "wrong-pass-fixture")
            assertThat(result).isInstanceOf(ServerSettingsValidationResult.AuthenticationError::class)
            assertThat(result.toString().contains("wrong-pass-fixture")).isEqualTo(false)
        }
    }

    @Test
    fun `untrusted certificate is reported with its chain for the certificate error screen`() {
        withServer { server ->
            val result = validate(JvmTrustedSocketFactory(), imap(server.imaps.port), "fixture-pass")
            assertThat(result).isInstanceOf(ServerSettingsValidationResult.CertificateError::class)
            assertThat((result as ServerSettingsValidationResult.CertificateError).certificateChain.size >= 1)
                .isEqualTo(true)
        }
    }

    @Test
    fun `editing the incoming server round trips and keeps the outgoing password`() {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
            val account = account()
            manager.createWithPasswords(account, AccountPasswords("old-incoming-fixture", "old-outgoing-fixture"))
            val loader = UtAccountStateLoader(manager)
            val updater = UtAccountServerSettingsUpdater(manager)

            val state = runBlocking { loader.loadAccountState(account.id) }
            assertThat(state?.incomingServerSettings?.password).isEqualTo("old-incoming-fixture")
            assertThat(state?.outgoingServerSettings?.password).isEqualTo("old-outgoing-fixture")

            val edited = state!!.incomingServerSettings!!.copy(host = "imap.example.invalid", password = "new-incoming")
            val result = runBlocking { updater.updateServerSettings(account.id, true, edited, null) }

            assertThat(result).isEqualTo(AccountUpdaterResult.Success(account.id))
            val stored = manager.findById(account.id)!!
            assertThat(stored.incoming.host).isEqualTo("imap.example.invalid")
            assertThat(stored.incoming.password).isNull()
            assertThat(stored.incoming.extra.isEmpty()).isEqualTo(true)
            assertThat(stored.outgoing).isEqualTo(account.outgoing)
            assertThat(stored.credentialKey).isNotEqualTo(account.credentialKey)
            assertThat(manager.passwords(account.id).incoming).isEqualTo("new-incoming")
            assertThat(manager.passwords(account.id).outgoing).isEqualTo("old-outgoing-fixture")
        }
    }

    @Test
    fun `editing a server without retyping the password keeps the stored credential`() {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
            val account = account()
            manager.createWithPasswords(account, AccountPasswords("old-incoming-fixture", "old-outgoing-fixture"))
            val updater = UtAccountServerSettingsUpdater(manager)

            val edited = account.outgoing.copy(port = 587, connectionSecurity = ConnectionSecurity.STARTTLS_REQUIRED)
            val result = runBlocking { updater.updateServerSettings(account.id, false, edited, null) }

            assertThat(result).isEqualTo(AccountUpdaterResult.Success(account.id))
            assertThat(manager.findById(account.id)!!.outgoing.port).isEqualTo(587)
            assertThat(manager.findById(account.id)!!.credentialKey).isEqualTo(account.credentialKey)
            assertThat(manager.passwords(account.id).incoming).isEqualTo("old-incoming-fixture")
        }
    }

    @Test
    fun `a changed outgoing password lands in the credential store and the superseded entry is removed`() {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val credentials = FakeCredentialStore()
            val manager = UtAccountManager(AccountSettingsStorage(database), credentials)
            val account = account()
            val other = account()
            manager.createWithPasswords(account, AccountPasswords("old-incoming-fixture", "old-outgoing-fixture"))
            manager.createWithPasswords(other, AccountPasswords("other-incoming-fixture", "other-outgoing-fixture"))
            val updater = UtAccountServerSettingsUpdater(manager)

            val edited = account.outgoing.copy(password = "new-outgoing-fixture")
            val result = runBlocking { updater.updateServerSettings(account.id, false, edited, null) }

            assertThat(result).isEqualTo(AccountUpdaterResult.Success(account.id))
            val replaced = manager.findById(account.id)!!
            assertThat(credentials.values.keys).isEqualTo(setOf(replaced.credentialKey, other.credentialKey))
            val stored = AccountPasswords.decode(credentials.read(replaced.credentialKey)!!)
            assertThat(stored.incoming).isEqualTo("old-incoming-fixture")
            assertThat(stored.outgoing).isEqualTo("new-outgoing-fixture")
            assertThat(manager.passwords(other.id).outgoing).isEqualTo("other-outgoing-fixture")
            assertThat(manager.hasPendingCredentialCleanup()).isEqualTo(false)
        }
    }

    @Test
    fun `a password changed on the edit screen is accepted by the server on the next sign in`() {
        withServer { server ->
            MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
                val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
                val account = account().copy(incoming = imap(server.imaps.port))
                manager.createWithPasswords(account, AccountPasswords("rejected-fixture", "rejected-fixture"))
                val sockets = ControlledTlsFixture.trusted()
                val before = manager.passwords(account.id).incoming
                assertThat(validate(sockets, account.incoming, before))
                    .isInstanceOf(ServerSettingsValidationResult.AuthenticationError::class)

                val entered = account.incoming.copy(password = "fixture-pass")
                runBlocking {
                    UtAccountServerSettingsUpdater(manager).updateServerSettings(account.id, true, entered, null)
                }

                val after = manager.passwords(account.id).incoming
                assertThat(validate(sockets, manager.findById(account.id)!!.incoming, after))
                    .isEqualTo(ServerSettingsValidationResult.Success)
            }
        }
    }

    @Test
    fun `unknown account and plaintext security are refused without writing`() {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
            val account = account()
            manager.createWithPasswords(account, AccountPasswords("old-incoming-fixture", "old-outgoing-fixture"))
            val updater = UtAccountServerSettingsUpdater(manager)

            val missing = AccountIdFactory.create()
            val notFound = runBlocking { updater.updateServerSettings(missing, true, account.incoming, null) }
            assertThat(notFound).isEqualTo(AccountUpdaterResult.Failure(AccountUpdaterFailure.AccountNotFound(missing)))

            val plain = account.incoming.copy(connectionSecurity = ConnectionSecurity.NONE)
            val refused = runBlocking { updater.updateServerSettings(account.id, true, plain, null) }
            assertThat(refused).isInstanceOf(AccountUpdaterResult.Failure::class)
            assertThat(manager.findById(account.id)).isEqualTo(account)
        }
    }

    @Test
    fun `loader returns nothing for an unknown account`() {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
            assertThat(runBlocking { UtAccountStateLoader(manager).loadAccountState(AccountIdFactory.create()) })
                .isNull()
        }
    }

    private fun withServer(block: (GreenMail) -> Unit) {
        ControlledTlsFixture.trust
        val server = GreenMail(
            arrayOf(
                ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_IMAPS),
                ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_SMTPS),
            ),
        )
        server.start()
        server.setUser("fixture@example.invalid", "fixture", "fixture-pass")
        try {
            block(server)
        } finally {
            server.stop()
        }
    }

    private fun validate(
        sockets: TrustedSocketFactory,
        settings: ServerSettings,
        password: String,
    ): ServerSettingsValidationResult {
        val logger = TestLogger()
        val useCase = ValidateServerSettings(
            authStateStorage = object : AuthStateStorage {
                override fun getAuthorizationState(): String? = null
                override fun updateAuthorizationState(authorizationState: String?) = Unit
            },
            imapValidator = ImapServerSettingsValidator(sockets, null, "fixture", "0", logger),
            pop3Validator = Pop3ServerSettingsValidator(sockets, logger),
            smtpValidator = SmtpServerSettingsValidator(sockets, null, logger),
        )
        return runBlocking { useCase.execute(settings.copy(password = password)) }
    }

    private fun imap(port: Int) = server("imap", port)
    private fun smtp(port: Int) = server("smtp", port)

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
