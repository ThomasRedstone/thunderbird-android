package com.fsck.k9.backends

import android.content.Context
import com.fsck.k9.mail.AuthenticationFailedException
import com.fsck.k9.mail.oauth.AuthStateStorage
import com.fsck.k9.mail.oauth.OAuth2TokenProvider
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import net.openid.appauth.AuthState
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationException.AuthorizationRequestErrors
import net.openid.appauth.AuthorizationException.GeneralErrors
import net.openid.appauth.AuthorizationService
import net.openid.appauth.ClientAuthentication
import net.openid.appauth.TokenRequest
import net.openid.appauth.TokenResponse
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.oauth.OAuthRefreshEngine
import net.thunderbird.core.oauth.OAuthRefreshEngineFactory
import net.thunderbird.core.oauth.OAuthRefreshException
import net.thunderbird.core.oauth.OAuthRefreshFailure
import net.thunderbird.core.oauth.OAuthRefreshOptions
import net.thunderbird.core.oauth.OAuthTokenSource
import net.thunderbird.core.oauth.OAuthTokenState

private const val TAG = "RealOAuth2TokenProvider"

/**
 * Sends the refresh request. The stored state stays AppAuth `AuthState` JSON; AppAuth also keeps doing the transport.
 */
internal fun interface TokenRequestPerformer {
    fun perform(
        request: TokenRequest,
        clientAuthentication: ClientAuthentication,
        callback: (TokenResponse?, AuthorizationException?) -> Unit,
    )
}

class RealOAuth2TokenProvider internal constructor(
    private val authStateStorage: AuthStateStorage,
    private val logger: Logger,
    private val tokenRequestPerformer: TokenRequestPerformer,
    engineFactory: OAuthRefreshEngineFactory,
    nowMillis: () -> Long,
) : OAuth2TokenProvider {
    constructor(
        context: Context,
        authStateStorage: AuthStateStorage,
        logger: Logger,
        engineFactory: OAuthRefreshEngineFactory,
    ) : this(
        authStateStorage = authStateStorage,
        logger = logger,
        tokenRequestPerformer = AuthorizationService(context).asPerformer(),
        engineFactory = engineFactory,
        nowMillis = System::currentTimeMillis,
    )

    private val engine: OAuthRefreshEngine<AppAuthTokenState> =
        engineFactory.create(OAuthRefreshOptions(nowMillis = nowMillis))
    private var requestFreshToken = false

    override val usernames: Set<String>
        get() {
            val idTokenClaims = parseAuthState().parsedIdToken?.additionalClaims.orEmpty()
            return buildSet {
                // https://learn.microsoft.com/en-us/entra/identity-platform/id-token-claims-reference#payload-claims
                // https://docs.azure.cn/en-us/entra/identity-platform/optional-claims-reference
                // requires profile scope
                idTokenClaims["preferred_username"]?.let { add(it.toString()) }
                // requires email scope
                idTokenClaims["email"]?.let { add(it.toString()) }
                // only present for v1.0 tokens
                idTokenClaims["unique_name"]?.let { add(it.toString()) }
                // requires profile scope
                idTokenClaims["upn"]?.let { add(it.toString()) }
                idTokenClaims["verified_primary_email"]?.let { verifiedPrimaryEmail ->
                    when (verifiedPrimaryEmail) {
                        is List<*> -> addAll(verifiedPrimaryEmail.map { it.toString() })
                        else -> add(verifiedPrimaryEmail.toString())
                    }
                }
                idTokenClaims["verified_secondary_email"]?.let { verifiedSecondaryEmail ->
                    when (verifiedSecondaryEmail) {
                        is List<*> -> addAll(verifiedSecondaryEmail.map { it.toString() })
                        else -> add(verifiedSecondaryEmail.toString())
                    }
                }
            }
        }

    @Suppress("TooGenericExceptionCaught", "ThrowsCount", "SwallowedException")
    override fun getToken(timeoutMillis: Long): String {
        val authState = parseAuthState()
        val oldAccessToken = authState.accessToken
        val source = AppAuthTokenSource(authState, oldAccessToken)

        val freshState = try {
            runBlocking {
                withTimeoutOrNull(timeoutMillis) {
                    engine.freshState(source, forceRefresh = requestFreshToken)
                }
            }
        } catch (e: RefreshCallFailed) {
            clearAuthorizationState(e.cause)
            throw AuthenticationFailedException(message = "Failed to fetch an access token", throwable = e.cause)
        } catch (e: InterruptedException) {
            clearAuthorizationState(e)
            throw AuthenticationFailedException(message = "Failed to fetch an access token", throwable = e)
        } catch (e: OAuthRefreshException) {
            val authException = e.cause as? AuthorizationException
            if (e.failure == OAuthRefreshFailure.TRANSIENT) {
                throw IOException("Error while fetching an access token", authException)
            }
            authStateStorage.updateAuthorizationState(authorizationState = null)
            throw AuthenticationFailedException(
                message = "Failed to fetch an access token",
                throwable = authException,
                messageFromServer = authException?.error,
            )
        }

        return freshState?.accessToken ?: throw AuthenticationFailedException("Failed to fetch an access token")
    }

    private fun clearAuthorizationState(cause: Throwable) {
        logger.warn(tag = TAG, throwable = cause) { "Failed to fetch an access token. Clearing authorization state." }
        authStateStorage.updateAuthorizationState(authorizationState = null)
    }

    override fun invalidateToken() {
        requestFreshToken = true
    }

    private fun parseAuthState(): AuthState {
        return authStateStorage
            .getAuthorizationState()
            ?.let { AuthState.jsonDeserialize(it) }
            ?: throw AuthenticationFailedException("Login required")
    }

    /** The AppAuth state read for this call. Refreshing it is what `performActionWithFreshTokens` does. */
    private inner class AppAuthTokenSource(
        private val authState: AuthState,
        private val oldAccessToken: String?,
    ) : OAuthTokenSource<AppAuthTokenState> {
        override suspend fun read() = AppAuthTokenState(authState)

        @Suppress("TooGenericExceptionCaught", "ThrowsCount")
        override suspend fun refresh(current: AppAuthTokenState): AppAuthTokenState {
            val outcome = try {
                suspendCancellableCoroutine<AuthorizationException?> { continuation ->
                    tokenRequestPerformer.perform(
                        authState.createTokenRefreshRequest(),
                        authState.clientAuthentication,
                    ) { response, exception ->
                        authState.update(response, exception)
                        continuation.resume(exception)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw RefreshCallFailed(e)
            }
            if (outcome != null) throw outcome.toRefreshException()
            return AppAuthTokenState(authState)
        }

        override suspend fun write(state: AppAuthTokenState) {
            // Only a changed token is stored, and only then is a requested refresh considered done.
            if (state.accessToken != oldAccessToken) {
                requestFreshToken = false
                authStateStorage.updateAuthorizationState(authorizationState = state.authState.jsonSerializeString())
            }
        }
    }
}

internal class AppAuthTokenState(val authState: AuthState) : OAuthTokenState {
    override val accessToken: String? get() = authState.accessToken
    override val refreshToken: String? get() = authState.refreshToken
    override val expiresAtMillis: Long? get() = authState.accessTokenExpirationTime

    override fun toString() = "AppAuthTokenState(redacted)"
}

/** Anything that is not an [AuthorizationException] result from the refresh call itself. */
private class RefreshCallFailed(override val cause: Throwable) : Exception()

private fun AuthorizationException.toRefreshException(): OAuthRefreshException {
    val failure = if (isNetworkOrServerError()) OAuthRefreshFailure.TRANSIENT else OAuthRefreshFailure.REAUTH_REQUIRED
    return OAuthRefreshException(failure = failure, cause = this)
}

private fun AuthorizationException.isNetworkOrServerError(): Boolean =
    this == GeneralErrors.NETWORK_ERROR ||
        this == GeneralErrors.SERVER_ERROR ||
        this == AuthorizationRequestErrors.SERVER_ERROR ||
        this == AuthorizationRequestErrors.TEMPORARILY_UNAVAILABLE

private fun AuthorizationService.asPerformer() = TokenRequestPerformer { request, clientAuthentication, callback ->
    performTokenRequest(request, clientAuthentication) { response, exception -> callback(response, exception) }
}
