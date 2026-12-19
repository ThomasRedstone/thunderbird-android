package net.thunderbird.app.ubuntutouch

import app.k9mail.feature.account.common.domain.entity.Account
import app.k9mail.feature.account.common.domain.entity.AccountOptions
import app.k9mail.feature.account.common.domain.entity.AuthorizationState
import app.k9mail.feature.account.oauth.domain.entity.OAuthSignInOutcome
import app.k9mail.feature.account.setup.AccountSetupExternalContract.AccountCreator.AccountCreatorResult
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import assertk.assertions.startsWith
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mail.oauth.AuthStateStorage
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import net.thunderbird.core.common.oauth.OAuthConfiguration
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The setup wizard's OAuth step against a fake loopback provider: browser, callback, exchange, then account. */
class UtWizardOAuthHostTest {
    @get:Rule val directory = TemporaryFolder()
    private lateinit var database: MailDatabase
    private lateinit var accounts: UtAccountManager
    private val raw = FakeCredentialStore()
    private val exchanges = AtomicInteger()
    private val configuration = OAuthConfiguration(
        "synthetic-client",
        listOf("mail"),
        "https://login.example.invalid/auth",
        "https://login.example.invalid/token",
        WIZARD_REDIRECT_PLACEHOLDER,
    )
    private var providers = registry()

    @Before
    fun open() {
        database = MailDatabase(directory.root.toPath().resolve("mail.sqlite"))
        accounts = UtAccountManager(AccountSettingsStorage(database), raw, providers)
    }

    @After
    fun close() = database.close()

    @Test
    fun `wizard configurations come from the registry with a placeholder redirect`() {
        assertThat(providers.wizardConfigurations())
            .isEqualTo(mapOf(listOf("imap.example.invalid", "smtp.example.invalid") to configuration))
        assertThat(OAuthProviderRegistry().wizardConfigurations()).isEqualTo(emptyMap())
    }

    @Test
    fun `sign-in holds the grant behind an opaque handle and the wizard can validate with it`() = runBlocking<Unit> {
        val host = host()
        val outcome = host.signIn(configuration, EMAIL)

        assertThat(outcome).isInstanceOf(OAuthSignInOutcome.Authorized::class)
        val state = (outcome as OAuthSignInOutcome.Authorized).state
        assertThat(state.value!!).startsWith("ut-wizard-oauth:")
        assertThat(state.value!!.contains("protected")).isFalse()
        assertThat(host.isAuthorized(state)).isTrue()
        assertThat(host.isAuthorized(AuthorizationState("ut-wizard-oauth:unknown"))).isFalse()
        assertThat(host.tokenProviderFactory.create(storage(state.value)).getToken(1000))
            .isEqualTo("protected-access")
        assertThat(raw.values.isEmpty()).isTrue()
    }

    @Test
    fun `wizard account is created from the pending grant and the handle is single use`() = runBlocking<Unit> {
        val host = host()
        val state = authorize(host)
        val creator = UtAccountCreator(accounts, providers, host)
        val id = AccountIdFactory.create()

        val result = creator.createAccount(account(id, state))

        assertThat(result).isEqualTo(AccountCreatorResult.Success(id))
        val saved = checkNotNull(accounts.findById(id))
        assertThat(saved.oauthProviderId).isEqualTo("controlled")
        assertThat(saved.incoming.authenticationType).isEqualTo(AuthType.XOAUTH2)
        val stored = OAuthTokenStore(ManagedOAuthCredentialStore(accounts))
            .read(OAuthGrant(saved.id, saved.credentialKey), providers.configurationFor(saved))
        assertThat(stored?.refreshToken).isEqualTo("protected-refresh")
        assertThat(host.isAuthorized(AuthorizationState(state))).isFalse()
        assertThat(creator.createAccount(account(AccountIdFactory.create(), state)))
            .isInstanceOf(AccountCreatorResult.Error::class)
        assertThat(accounts.findAll().size).isEqualTo(1)
    }

    @Test
    fun `a grant for another address is refused`() = runBlocking<Unit> {
        val host = host()
        val state = authorize(host)
        val result = UtAccountCreator(accounts, providers, host)
            .createAccount(account(AccountIdFactory.create(), state, email = "other@example.invalid"))
        assertThat(result).isInstanceOf(AccountCreatorResult.Error::class)
        assertThat(accounts.findAll().isEmpty()).isTrue()
    }

    @Test
    fun `servers outside the provider allowlist are refused`() = runBlocking<Unit> {
        val host = host()
        val state = authorize(host)
        val result = UtAccountCreator(accounts, providers, host).createAccount(
            account(
                AccountIdFactory.create(),
                state,
                smtpPort = 465,
                smtpSecurity = ConnectionSecurity.SSL_TLS_REQUIRED,
            ),
        )
        assertThat(result).isInstanceOf(AccountCreatorResult.Error::class)
        assertThat(accounts.findAll().isEmpty()).isTrue()
        assertThat(raw.values.isEmpty()).isTrue()
    }

    @Test
    fun `mixed OAuth and password authentication is refused`() = runBlocking<Unit> {
        val host = host()
        val state = authorize(host)
        val account = account(AccountIdFactory.create(), state).let {
            it.copy(outgoingServerSettings = it.outgoingServerSettings.copy(authenticationType = AuthType.PLAIN))
        }
        assertThat(UtAccountCreator(accounts, providers, host).createAccount(account))
            .isInstanceOf(AccountCreatorResult.Error::class)
        assertThat(accounts.findAll().isEmpty()).isTrue()
    }

    @Test
    fun `identity policy is verified before anything is stored`() = runBlocking<Unit> {
        providers = registry(identity = OAuthIdentityPolicy("https://login.example.invalid/profile"))
        accounts = UtAccountManager(AccountSettingsStorage(database), raw, providers)
        val host = host()
        val wrong = UtAccountCreator(
            accounts,
            providers,
            host,
            HttpsOAuthIdentityVerifier(OAuthIdentityHttp { _, _ -> profile("other@example.invalid") }),
        )
        assertThat(wrong.createAccount(account(AccountIdFactory.create(), authorize(host))))
            .isInstanceOf(AccountCreatorResult.Error::class)
        assertThat(accounts.findAll().isEmpty()).isTrue()
        assertThat(raw.values.isEmpty()).isTrue()

        val right = UtAccountCreator(
            accounts,
            providers,
            host,
            HttpsOAuthIdentityVerifier(OAuthIdentityHttp { _, _ -> profile(EMAIL) }),
        )
        val id = AccountIdFactory.create()
        assertThat(right.createAccount(account(id, authorize(host)))).isEqualTo(AccountCreatorResult.Success(id))
    }

    @Test
    fun `denied consent cancels and holds nothing`() = runBlocking<Unit> {
        val host = host(OAuthBrowser { respond(it, denied = true) })
        assertThat(host.signIn(configuration, EMAIL)).isEqualTo(OAuthSignInOutcome.Canceled)
        assertThat(exchanges.get()).isEqualTo(0)
    }

    @Test
    fun `an unregistered configuration never opens the browser`() = runBlocking<Unit> {
        val host = host(OAuthBrowser { error("must not open") })
        val outcome = host.signIn(configuration.copy(clientId = "someone-else"), EMAIL)
        assertThat(outcome).isInstanceOf(OAuthSignInOutcome.Failed::class)
    }

    @Test
    fun `a browser that cannot open is reported as such`() = runBlocking<Unit> {
        val host = host(OAuthBrowser { throw OAuthBrowserException() })
        assertThat(host.signIn(configuration, EMAIL)).isEqualTo(OAuthSignInOutcome.BrowserNotAvailable)
    }

    @Test
    fun `held grants expire`() = runBlocking<Unit> {
        var now = 0L
        val host = host(now = { now })
        val state = authorize(host)
        now += 31L * 60 * 1_000_000_000
        assertThat(host.isAuthorized(AuthorizationState(state))).isFalse()
        assertThat(host.take(state)).isNull()
    }

    @Test
    fun `without a pending grant an OAuth account is refused`() = runBlocking<Unit> {
        val result = UtAccountCreator(accounts, providers, host())
            .createAccount(account(AccountIdFactory.create(), "ut-wizard-oauth:none"))
        assertThat(result).isInstanceOf(AccountCreatorResult.Error::class)
        assertThat(UtAccountCreator(accounts).createAccount(account(AccountIdFactory.create(), null)))
            .isInstanceOf(AccountCreatorResult.Error::class)
        assertThat(accounts.findAll().isEmpty()).isTrue()
    }

    @Test
    fun `denial then retry succeeds and only the retry holds a grant`() = runBlocking<Unit> {
        var denied = true
        val host = host(OAuthBrowser { respond(it, denied) })
        assertThat(host.signIn(configuration, EMAIL)).isEqualTo(OAuthSignInOutcome.Canceled)
        assertThat(raw.values.isEmpty()).isTrue()
        assertThat(accounts.findAll().isEmpty()).isTrue()
        denied = false
        val retry = host.signIn(configuration, EMAIL)
        assertThat(retry).isInstanceOf(OAuthSignInOutcome.Authorized::class)
        assertThat(host.isAuthorized((retry as OAuthSignInOutcome.Authorized).state)).isTrue()
        assertThat(exchanges.get()).isEqualTo(1)
    }

    @Test
    fun `cancelling the sign-in closes the loopback receiver and holds nothing`() = runBlocking<Unit> {
        val dispatched = CompletableDeferred<URI>()
        val host = host(OAuthBrowser { dispatched.complete(it) })
        val attempt = async(Dispatchers.IO) { host.signIn(configuration, EMAIL) }
        val uri = withTimeout(5000) { dispatched.await() }
        attempt.cancelAndJoin()
        assertClosed(uri)
        assertThat(exchanges.get()).isEqualTo(0)
        assertThat(host.take("ut-wizard-oauth:none")).isNull()
        assertThat(accounts.findAll().isEmpty()).isTrue()
    }

    @Test
    fun `an empty registry offers no wizard sign-in and never opens the browser`() = runBlocking<Unit> {
        providers = OAuthProviderRegistry()
        val host = host(OAuthBrowser { error("must not open") })
        assertThat(providers.wizardConfigurations()).isEqualTo(emptyMap())
        assertThat(host.signIn(configuration, EMAIL)).isInstanceOf(OAuthSignInOutcome.Failed::class)
    }

    @Test
    fun `a failed commit leaves the keyring untouched and the wizard can retry`() = runBlocking<Unit> {
        val host = host()
        val first = authorize(host)
        raw.locked = true
        val failed = UtAccountCreator(
            accounts,
            providers,
            host,
        ).createAccount(account(AccountIdFactory.create(), first))
        assertThat(failed).isInstanceOf(AccountCreatorResult.Error::class)
        assertThat(accounts.findAll().isEmpty()).isTrue()
        assertThat(raw.values.isEmpty()).isTrue()
        raw.locked = false
        val id = AccountIdFactory.create()
        assertThat(UtAccountCreator(accounts, providers, host).createAccount(account(id, authorize(host))))
            .isEqualTo(AccountCreatorResult.Success(id))
    }

    private suspend fun authorize(host: UtWizardOAuthHost): String {
        val outcome = host.signIn(configuration, EMAIL) as OAuthSignInOutcome.Authorized
        return checkNotNull(outcome.state.value).also { assertThat(host.take("x")).isNull() }
    }

    private fun host(browser: OAuthBrowser = OAuthBrowser { respond(it) }, now: () -> Long = System::nanoTime) =
        UtWizardOAuthHost(
            providers,
            browser,
            OAuthTokenClient(
                OAuthTokenHttp { _, parameters ->
                    exchanges.incrementAndGet()
                    assertThat(parameters["code"]).isEqualTo("synthetic-code")
                    assertThat(parameters["code_verifier"]).isNotNull()
                    tokenReply()
                },
            ),
            { OAuthLoopbackReceiver.open(it, 2000, 50) },
            now,
        )

    private fun registry(identity: OAuthIdentityPolicy? = null) = OAuthProviderRegistry(
        listOf(
            OAuthProviderSpec(
                "controlled",
                configuration,
                OAuthMailServer("imap.example.invalid", 993, ConnectionSecurity.SSL_TLS_REQUIRED),
                OAuthMailServer("smtp.example.invalid", 587, ConnectionSecurity.STARTTLS_REQUIRED),
                requiredScopes = setOf("mail"),
                identityPolicy = identity,
            ),
        ),
    )

    private fun account(
        id: net.thunderbird.feature.account.AccountId,
        state: String?,
        email: String = EMAIL,
        smtpPort: Int = 587,
        smtpSecurity: ConnectionSecurity = ConnectionSecurity.STARTTLS_REQUIRED,
    ) = Account(
        id = id,
        emailAddress = email,
        incomingServerSettings = server("imap", 993, ConnectionSecurity.SSL_TLS_REQUIRED, email),
        outgoingServerSettings = server("smtp", smtpPort, smtpSecurity, email),
        authorizationState = state,
        specialFolderSettings = null,
        options = AccountOptions("Work", "User", null, 15, 25, false),
    )

    private fun server(type: String, port: Int, security: ConnectionSecurity, user: String) = ServerSettings(
        type,
        "$type.example.invalid",
        port,
        security,
        AuthType.XOAUTH2,
        user,
        null,
        null,
    )

    private fun storage(value: String?) = object : AuthStateStorage {
        override fun getAuthorizationState(): String? = value
        override fun updateAuthorizationState(authorizationState: String?) = Unit
    }

    private fun tokenReply() = OAuthHttpReply(
        200,
        "application/json",
        """{"access_token":"protected-access","refresh_token":"protected-refresh",
            "token_type":"Bearer","expires_in":3600,"scope":"mail"}""".toByteArray(),
    )

    private fun profile(email: String) = OAuthHttpReply(
        200,
        "application/json",
        """{"sub":"profile-subject","email":"$email","email_verified":true}""".toByteArray(),
    )

    private fun query(uri: URI): Map<String, String> = uri.rawQuery.split('&').associate {
        val parts = it.split('=', limit = 2)
        URLDecoder.decode(parts[0], Charsets.UTF_8) to URLDecoder.decode(parts[1], Charsets.UTF_8)
    }

    private fun respond(authorization: URI, denied: Boolean = false) {
        val parameters = query(authorization)
        val redirect = URI(parameters.getValue("redirect_uri"))
        val result = if (denied) "error=access_denied" else "code=synthetic-code"
        Socket(redirect.host, redirect.port).use { socket ->
            socket.getOutputStream().write(
                (
                    "GET ${redirect.path}?state=${parameters.getValue("state")}&$result HTTP/1.1\r\n" +
                        "Host: ${redirect.authority}\r\n\r\n"
                    ).toByteArray(),
            )
        }
    }

    private fun assertClosed(uri: URI) {
        val redirect = URI(query(uri).getValue("redirect_uri"))
        assertThat(runCatching { Socket(redirect.host, redirect.port).use { } }.isFailure).isTrue()
    }

    private companion object {
        const val EMAIL = "fixture@example.invalid"
    }
}
