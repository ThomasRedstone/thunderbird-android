package app.k9mail.feature.account.oauth.data

import app.k9mail.feature.account.common.domain.entity.AuthorizationState
import app.k9mail.feature.account.oauth.domain.AccountOAuthDomainContract
import app.k9mail.feature.account.oauth.domain.entity.AuthorizationIntentResult
import app.k9mail.feature.account.oauth.domain.entity.AuthorizationResult
import app.k9mail.feature.account.oauth.domain.entity.OAuthAuthorizationException
import app.k9mail.feature.account.oauth.domain.entity.OAuthAuthorizationResponse
import app.k9mail.feature.account.oauth.domain.entity.OAuthIntent
import net.thunderbird.core.common.oauth.OAuthConfiguration

/**
 * Desktop JVM has no OAuth implementation: every server is reported as not supported.
 */
internal class UnsupportedAuthorizationRepository : AccountOAuthDomainContract.AuthorizationRepository {
    override fun getAuthorizationRequestIntent(
        configuration: OAuthConfiguration,
        emailAddress: String,
    ): AuthorizationIntentResult = AuthorizationIntentResult.NotSupported

    override suspend fun getAuthorizationResponse(intent: OAuthIntent): OAuthAuthorizationResponse? = null

    override suspend fun getAuthorizationException(intent: OAuthIntent): OAuthAuthorizationException? = null

    override suspend fun getExchangeToken(response: OAuthAuthorizationResponse): AuthorizationResult =
        AuthorizationResult.Canceled
}

/**
 * Desktop JVM has no OAuth implementation, so no authorization state is ever authorized.
 */
internal class UnsupportedAuthorizationStateRepository : AccountOAuthDomainContract.AuthorizationStateRepository {
    override fun isAuthorized(authorizationState: AuthorizationState): Boolean = false
}
