package net.thunderbird.app.ubuntutouch

import app.k9mail.feature.account.common.domain.entity.AuthorizationState
import app.k9mail.feature.account.oauth.OAuthSignInHost
import app.k9mail.feature.account.oauth.domain.entity.OAuthSignInOutcome
import com.fsck.k9.mail.AuthenticationFailedException
import com.fsck.k9.mail.oauth.AuthStateStorage
import com.fsck.k9.mail.oauth.OAuth2TokenProvider
import com.fsck.k9.mail.oauth.OAuth2TokenProviderFactory
import java.net.URI
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.thunderbird.core.common.oauth.OAuthConfiguration

/** A completed browser sign-in, held in memory until the wizard creates the account or abandons it. */
internal class PendingOAuthGrant(
    val configuration: OAuthConfiguration,
    val emailAddress: String,
    val tokens: OAuthTokens,
    val createdAtNanos: Long,
) {
    override fun toString(): String = "PendingOAuthGrant(redacted)"
}

/**
 * Runs the setup wizard's OAuth step with the port's loopback receiver, browser and token client.
 *
 * The wizard only ever sees an opaque random handle as its authorization state; tokens stay here. Nothing is
 * written to the keyring until [UtAccountCreator] takes the grant and applies the registry's scope and identity
 * checks through [UtAccountManager.createWithOAuth].
 */
internal class UtWizardOAuthHost(
    private val providers: OAuthProviderRegistry,
    private val browser: OAuthBrowser,
    private val tokens: OAuthTokenClient,
    private val receiver: ((URI) -> OAuthConfiguration) -> OAuthLoopbackReceiver = { OAuthLoopbackReceiver.open(it) },
    private val now: () -> Long = System::nanoTime,
) : OAuthSignInHost {
    private val pending = LinkedHashMap<String, PendingOAuthGrant>()
    private val random = SecureRandom()

    override suspend fun signIn(configuration: OAuthConfiguration, emailAddress: String): OAuthSignInOutcome {
        if (providers.wizardConfigurations().values.none { it.sameRegistration(configuration) }) {
            return OAuthSignInOutcome.Failed(AuthenticationFailedException("OAuth provider unavailable"))
        }
        return withContext(Dispatchers.IO) {
            var allocated: OAuthConfiguration? = null
            try {
                receiver { redirect ->
                    configuration.copy(redirectUri = redirect.toASCIIString()).also { allocated = it }
                }.use { callback ->
                    try {
                        browser.open(callback.authorizationUri)
                    } catch (_: OAuthBrowserException) {
                        return@withContext OAuthSignInOutcome.BrowserNotAvailable
                    }
                    val authorized = callback.await() as? OAuthCallback.Authorized
                        ?: return@withContext OAuthSignInOutcome.Canceled
                    val granted = tokens.exchange(checkNotNull(allocated), authorized)
                    OAuthSignInOutcome.Authorized(AuthorizationState(hold(configuration, emailAddress, granted)))
                }
            } catch (e: OAuthLoopbackException) {
                OAuthSignInOutcome.Failed(e)
            }
        }
    }

    override fun isAuthorized(state: AuthorizationState): Boolean = synchronized(pending) {
        expire()
        state.value?.let { pending.containsKey(it) } ?: false
    }

    /** Removes and returns the grant; a handle is good for one account. */
    fun take(state: String?): PendingOAuthGrant? = synchronized(pending) {
        expire()
        state?.let { pending.remove(it) }
    }

    /** Short-lived access for the wizard's server checks; refresh is left to the stored account. */
    val tokenProviderFactory = OAuth2TokenProviderFactory { storage -> PendingGrantTokenProvider(storage) }

    private fun peek(state: String?): PendingOAuthGrant? = synchronized(pending) {
        expire()
        state?.let { pending[it] }
    }

    private fun hold(configuration: OAuthConfiguration, emailAddress: String, granted: OAuthTokens): String {
        val bytes = ByteArray(HANDLE_BYTES).also(random::nextBytes)
        val handle = HANDLE_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        synchronized(pending) {
            expire()
            while (pending.size >= MAX_PENDING) pending.remove(pending.keys.first())
            pending[handle] = PendingOAuthGrant(
                configuration.copy(redirectUri = WIZARD_REDIRECT_PLACEHOLDER),
                emailAddress,
                granted,
                now(),
            )
        }
        return handle
    }

    private fun expire() {
        val cutoff = now() - LIFETIME_NANOS
        pending.values.removeAll { it.createdAtNanos - cutoff < 0 }
    }

    private inner class PendingGrantTokenProvider(private val storage: AuthStateStorage) : OAuth2TokenProvider {
        override val usernames: Set<String> get() = emptySet()

        override fun getToken(timeoutMillis: Long): String {
            val grant = peek(storage.getAuthorizationState())
                ?: throw AuthenticationFailedException("OAuth sign-in expired; sign in again")
            if (grant.tokens.expiresAtMillis <= System.currentTimeMillis()) {
                throw AuthenticationFailedException("OAuth sign-in expired; sign in again")
            }
            return grant.tokens.accessToken
        }

        override fun invalidateToken() = Unit
    }

    override fun toString(): String = "UtWizardOAuthHost(redacted)"
}

private const val HANDLE_PREFIX = "ut-wizard-oauth:"
private const val HANDLE_BYTES = 32
private const val MAX_PENDING = 4
private const val LIFETIME_NANOS = 30L * 60 * 1_000_000_000
