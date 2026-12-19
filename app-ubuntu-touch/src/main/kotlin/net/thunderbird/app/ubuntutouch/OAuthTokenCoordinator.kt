package net.thunderbird.app.ubuntutouch

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import net.thunderbird.core.common.oauth.OAuthConfiguration
import net.thunderbird.core.oauth.OAuthRefreshEngine
import net.thunderbird.core.oauth.OAuthRefreshEngineFactory
import net.thunderbird.core.oauth.OAuthRefreshException
import net.thunderbird.core.oauth.OAuthRefreshFailure
import net.thunderbird.core.oauth.OAuthRefreshOptions
import net.thunderbird.core.oauth.OAuthTokenSource
import net.thunderbird.core.oauth.OAuthTokenState
import net.thunderbird.core.oauth.internal.DefaultOAuthRefreshEngineFactory

/**
 * Share one coordinator across mail operations. No background scope or persistent plaintext cache is created.
 *
 * Expiry, refresh coalescing and write-before-return of rotated refresh tokens come from the shared
 * [OAuthRefreshEngine] (the one Thunderbird for Android uses); this class adds the UT grant registry, the
 * configuration binding, scope and identity gates and the protected store.
 */
internal class OAuthTokenCoordinator(
    private val store: OAuthTokenStore,
    private val client: OAuthTokenClient,
    private val engineFactory: OAuthRefreshEngineFactory = DefaultOAuthRefreshEngineFactory(),
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    private val registryLock = Any()
    private val entries = mutableMapOf<OAuthGrant, Entry>()

    suspend fun token(
        grant: OAuthGrant,
        configuration: OAuthConfiguration,
        requiredScopes: Set<String> = emptySet(),
        identity: OAuthIdentityRequirement? = null,
    ): String = withGrant(grant) { engine ->
        val snapshot = configuration.snapshot()
        val required = requiredScopes.toSet()
        require(nowMillis() >= 0) { "Invalid OAuth clock" }
        val state = try {
            engine.freshState(GrantSource(grant, snapshot))
        } catch (failure: OAuthRefreshException) {
            throw failure.toTokenException()
        }
        if (state.tokens.expiresAtMillis <= nowMillis()) throw OAuthTokenException(OAuthTokenFailure.UNAVAILABLE)
        state.tokens.requireScopes(required)
        state.tokens.requireIdentity(identity)
        state.tokens.accessToken
    }

    /** The caller must already have validated its grant-setup generation and authorization result. */
    suspend fun storeGrant(
        grant: OAuthGrant,
        configuration: OAuthConfiguration,
        tokens: OAuthTokens,
    ) = withGrant(grant) { engine ->
        val snapshot = configuration.snapshot()
        engine.replace(GrantSource(grant, snapshot), GrantState(snapshot, tokens))
    }

    /** Reject only the actual issued token; a delayed failure must not invalidate a newer concurrent refresh. */
    suspend fun invalidate(
        grant: OAuthGrant,
        configuration: OAuthConfiguration,
        rejectedAccessToken: String,
    ) = withGrant(grant) { engine ->
        val snapshot = configuration.snapshot()
        engine.update(GrantSource(grant, snapshot)) { current ->
            if (current.tokens.accessToken != rejectedAccessToken) {
                null
            } else {
                with(current.tokens) {
                    GrantState(snapshot, OAuthTokens(accessToken, refreshToken, 0, scopes, grantScopes, identity))
                }
            }
        }
    }

    /** Account removal must call this as part of its credential cleanup; no remote revocation is implied. */
    suspend fun delete(grant: OAuthGrant) = withGrant(grant, forgetWhenIdle = true) { engine ->
        withContext(NonCancellable) { engine.discardPendingWrite { store.delete(grant) } }
    }

    private suspend fun <T> withGrant(
        grant: OAuthGrant,
        forgetWhenIdle: Boolean = false,
        operation: suspend (OAuthRefreshEngine<GrantState>) -> T,
    ): T =
        withContext(Dispatchers.IO) {
            val entry = synchronized(registryLock) {
                entries.getOrPut(grant) { Entry(engineFactory.create(OAuthRefreshOptions(nowMillis = nowMillis))) }
                    .also { it.users++ }
            }
            try {
                try {
                    operation(entry.engine)
                } catch (failure: StaleOAuthGrantException) {
                    withContext(NonCancellable) { entry.engine.discardPendingWrite() }
                    throw failure
                }
            } finally {
                synchronized(registryLock) {
                    entry.users--
                    // Idle entries stay so a rejected refresh token is not resent; deletion forgets them.
                    if (forgetWhenIdle && entry.users == 0 && !entry.engine.hasPendingWrite) entries.remove(grant)
                }
            }
        }

    override fun toString(): String = "OAuthTokenCoordinator(redacted)"

    private class Entry(val engine: OAuthRefreshEngine<GrantState>) {
        var users = 0
    }

    /** The stored tokens plus the configuration they were obtained under. */
    private class GrantState(val configuration: OAuthConfiguration, val tokens: OAuthTokens) : OAuthTokenState {
        override val accessToken: String get() = tokens.accessToken
        override val refreshToken: String? get() = tokens.refreshToken
        override val expiresAtMillis: Long get() = tokens.expiresAtMillis

        fun matches(other: OAuthConfiguration): Boolean = configuration.clientId == other.clientId &&
            configuration.authorizationEndpoint == other.authorizationEndpoint &&
            configuration.tokenEndpoint == other.tokenEndpoint &&
            configuration.scopes.toSet() == other.scopes.toSet()

        override fun toString(): String = "GrantState(redacted)"
    }

    private inner class GrantSource(
        private val grant: OAuthGrant,
        private val configuration: OAuthConfiguration,
    ) : OAuthTokenSource<GrantState> {
        override suspend fun read(): GrantState? = store.read(grant, configuration)?.let {
            GrantState(configuration, it)
        }

        override suspend fun write(state: GrantState) {
            if (!state.matches(configuration)) throw OAuthTokenStorageException()
            store.write(grant, state.configuration, state.tokens)
        }

        override suspend fun refresh(current: GrantState): GrantState = try {
            GrantState(configuration, client.refresh(configuration, current.tokens))
        } catch (failure: OAuthTokenException) {
            throw OAuthRefreshException(failure.reason.toRefreshFailure(), cause = failure)
        }
    }
}

private fun OAuthConfiguration.snapshot(): OAuthConfiguration = copy(scopes = scopes.toList())

private fun OAuthRefreshException.toTokenException(): OAuthTokenException =
    cause as? OAuthTokenException ?: OAuthTokenException(failure.toTokenFailure())

internal fun OAuthRefreshFailure.toTokenFailure(): OAuthTokenFailure = when (this) {
    OAuthRefreshFailure.REAUTH_REQUIRED -> OAuthTokenFailure.REAUTH_REQUIRED
    OAuthRefreshFailure.TRANSIENT -> OAuthTokenFailure.UNAVAILABLE
    OAuthRefreshFailure.CONFIGURATION -> OAuthTokenFailure.CONFIGURATION
    OAuthRefreshFailure.INVALID_RESPONSE -> OAuthTokenFailure.INVALID_RESPONSE
}

private fun OAuthTokenFailure.toRefreshFailure(): OAuthRefreshFailure = when (this) {
    OAuthTokenFailure.REAUTH_REQUIRED -> OAuthRefreshFailure.REAUTH_REQUIRED
    OAuthTokenFailure.UNAVAILABLE -> OAuthRefreshFailure.TRANSIENT
    OAuthTokenFailure.CONFIGURATION -> OAuthRefreshFailure.CONFIGURATION
    OAuthTokenFailure.INVALID_RESPONSE, OAuthTokenFailure.INSUFFICIENT_SCOPE -> OAuthRefreshFailure.INVALID_RESPONSE
}
