package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.AuthenticationFailedException
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import net.thunderbird.core.common.oauth.OAuthConfiguration
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UtLegacyAccountsOAuthTest {
    @get:Rule val directory = TemporaryFolder()
    private val configuration = OAuthConfiguration(
        "synthetic",
        listOf("mail"),
        "https://login.example.invalid/auth",
        "https://login.example.invalid/token",
        "http://127.0.0.1:49152/callback",
    )
    private val registry = OAuthProviderRegistry(
        listOf(
            OAuthProviderSpec(
                "controlled",
                configuration,
                OAuthMailServer("imap.example.invalid", 993, ConnectionSecurity.SSL_TLS_REQUIRED),
                OAuthMailServer("smtp.example.invalid", 587, ConnectionSecurity.STARTTLS_REQUIRED),
                requiredScopes = setOf("mail"),
            ),
        ),
    )
    private val secrets = FakeCredentialStore()
    private lateinit var database: MailDatabase
    private lateinit var accounts: UtAccountManager

    @org.junit.Before
    fun setUp() {
        database = MailDatabase(directory.root.toPath().resolve("mail.sqlite"))
        accounts = UtAccountManager(AccountSettingsStorage(database), secrets, registry)
    }

    @After
    fun tearDown() = database.close()

    private fun oauthAccount() = registry.candidate("controlled", "OAuth", "fixture@example.invalid", null)

    private fun grantedAccount(): UtMailAccount = oauthAccount().also {
        accounts.createWithOAuth(it, OAuthTokens("access", "refresh", 500_000, setOf("mail")))
    }

    @Test
    fun `an OAuth account with stored tokens gets an engine grant state and no secret`() {
        val account = grantedAccount()
        val legacy = UtLegacyAccounts(accounts).findById(account.id)!!
        assertThat(legacy.oAuthState).isEqualTo(UT_OAUTH_GRANT_STATE)
        assertThat(legacy.incomingServerSettings.authenticationType).isEqualTo(AuthType.XOAUTH2)
    }

    @Test
    fun `an OAuth account whose tokens are missing has no grant state instead of crashing`() {
        val account = grantedAccount()
        secrets.values.remove(account.credentialKey)
        assertThat(UtLegacyAccounts(accounts).findById(account.id)!!.oAuthState).isNull()
    }

    @Test
    fun `an unreadable protected store reads as no grant`() {
        val account = grantedAccount()
        secrets.locked = true
        assertThat(UtLegacyAccounts(accounts).findById(account.id)!!.oAuthState).isNull()
    }

    @Test
    fun `a password account is unchanged`() {
        val account = UtMailAccount(
            AccountIdFactory.create(),
            "Password",
            "fixture@example.invalid",
            settings("imap", 993),
            settings("smtp", 587),
            UUID.randomUUID().toString(),
        )
        accounts.createWithPasswords(account, AccountPasswords("secret-in", "secret-out"))
        val legacy = UtLegacyAccounts(accounts).findById(account.id)!!
        assertThat(legacy.oAuthState).isNull()
        assertThat(legacy.incomingServerSettings.password).isEqualTo("secret-in")
        assertThat(legacy.outgoingServerSettings.password).isEqualTo("secret-out")
    }

    @Test
    fun `the engine's token provider refreshes through the port client and writes the token back`() {
        val account = grantedAccount()
        val grant = OAuthGrant(account.id, account.credentialKey)
        val store = OAuthTokenStore(secrets)
        store.write(grant, configuration, OAuthTokens("stale", "refresh", 0, setOf("mail")))
        val calls = AtomicInteger()
        val coordinator = OAuthTokenCoordinator(
            store,
            OAuthTokenClient(
                OAuthTokenHttp { _, _ ->
                    calls.incrementAndGet()
                    OAuthHttpReply(
                        200,
                        "application/json",
                        """{"access_token":"fresh","refresh_token":"rotated","token_type":"Bearer","expires_in":3600,
                            "scope":"mail"}""".toByteArray(),
                    )
                },
            ) { 0 },
        ) { 0 }
        OAuthMailAuthentication(registry, coordinator).tokenProvider(account).use {
            assertThat(it.getToken(1000)).isEqualTo("fresh")
        }
        assertThat(calls.get()).isEqualTo(1)
        assertThat(store.read(grant, configuration)).isNotNull()
        assertThat(store.read(grant, configuration)!!.refreshToken).isEqualTo("rotated")
        assertThat(UtLegacyAccounts(accounts).findById(account.id)!!.oAuthState).isEqualTo(UT_OAUTH_GRANT_STATE)
    }

    @Test
    fun `a missing token gives an authentication error from the token provider`() {
        val account = grantedAccount()
        secrets.values.remove(account.credentialKey)
        val coordinator = OAuthTokenCoordinator(
            OAuthTokenStore(secrets),
            OAuthTokenClient(OAuthTokenHttp { _, _ -> error("No token to refresh") }),
        ) { 0 }
        OAuthMailAuthentication(registry, coordinator).tokenProvider(account).use {
            val failure = runCatching { it.getToken(1000) }.exceptionOrNull()
            assertThat(failure is AuthenticationFailedException).isEqualTo(true)
        }
    }

    private fun settings(type: String, port: Int) = ServerSettings(
        type,
        "$type.example.invalid",
        port,
        ConnectionSecurity.SSL_TLS_REQUIRED,
        AuthType.PLAIN,
        "fixture@example.invalid",
        null,
        null,
    )
}
