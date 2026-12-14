package app.k9mail.feature.account.oauth.data

import app.k9mail.feature.account.common.domain.entity.AuthorizationState
import app.k9mail.feature.account.oauth.OAuthSignInHost
import app.k9mail.feature.account.oauth.domain.AccountOAuthDomainContract
import app.k9mail.feature.account.oauth.domain.entity.AuthorizationIntentResult
import app.k9mail.feature.account.oauth.domain.entity.AuthorizationResult
import app.k9mail.feature.account.oauth.domain.entity.OAuthAuthorizationException
import app.k9mail.feature.account.oauth.domain.entity.OAuthAuthorizationResponse
import app.k9mail.feature.account.oauth.domain.entity.OAuthIntent
import app.k9mail.feature.account.oauth.domain.entity.OAuthSignInOutcome
import net.thunderbird.core.common.oauth.OAuthConfiguration

/**
 * Desktop JVM OAuth: delegates to the bound [OAuthSignInHost], and reports every server as not supported when
 * no host is bound.
 */
internal class UnsupportedAuthorizationRepository(
    private val host: OAuthSignInHost? = null,
) : AccountOAuthDomainContract.AuthorizationRepository {
    override fun getAuthorizationRequestIntent(
        configuration: OAuthConfiguration,
        emailAddress: String,
    ): AuthorizationIntentResult {
        val host = host ?: return AuthorizationIntentResult.NotSupported
        return AuthorizationIntentResult.Success(
            OAuthIntent(configuration, emailAddress, signIn = { host.signIn(configuration, emailAddress) }),
        )
    }

    override suspend fun getAuthorizationResponse(intent: OAuthIntent): OAuthAuthorizationResponse? =
        (intent.outcome as? OAuthSignInOutcome.Authorized)?.let { OAuthAuthorizationResponse(it.state) }

    override suspend fun getAuthorizationException(intent: OAuthIntent): OAuthAuthorizationException? =
        when (val outcome = intent.outcome) {
            is OAuthSignInOutcome.Failed -> OAuthAuthorizationException(outcome.error.message, outcome.error)
            OAuthSignInOutcome.BrowserNotAvailable -> OAuthAuthorizationException("No browser available")
            else -> null
        }

    override suspend fun getExchangeToken(response: OAuthAuthorizationResponse): AuthorizationResult =
        AuthorizationResult.Success(response.state)
}

/** Delegates to the bound host; with no host, no authorization state is ever authorized. */
internal class UnsupportedAuthorizationStateRepository(
    private val host: OAuthSignInHost? = null,
) : AccountOAuthDomainContract.AuthorizationStateRepository {
    override fun isAuthorized(authorizationState: AuthorizationState): Boolean =
        host?.isAuthorized(authorizationState) ?: false
}
