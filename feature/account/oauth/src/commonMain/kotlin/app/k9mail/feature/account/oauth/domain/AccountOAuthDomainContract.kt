package app.k9mail.feature.account.oauth.domain

import app.k9mail.feature.account.common.domain.entity.AuthorizationState
import app.k9mail.feature.account.oauth.domain.entity.AuthorizationIntentResult
import app.k9mail.feature.account.oauth.domain.entity.AuthorizationResult
import app.k9mail.feature.account.oauth.domain.entity.OAuthAuthorizationException
import app.k9mail.feature.account.oauth.domain.entity.OAuthAuthorizationResponse
import app.k9mail.feature.account.oauth.domain.entity.OAuthIntent
import net.thunderbird.core.common.oauth.OAuthConfiguration

interface AccountOAuthDomainContract {

    interface UseCase {
        fun interface GetOAuthRequestIntent {
            fun execute(hostname: String, emailAddress: String): AuthorizationIntentResult
        }

        fun interface FinishOAuthSignIn {
            suspend fun execute(intent: OAuthIntent): AuthorizationResult
        }

        fun interface CheckIsGoogleSignIn {
            fun execute(hostname: String): Boolean
        }
    }

    interface AuthorizationRepository {
        fun getAuthorizationRequestIntent(
            configuration: OAuthConfiguration,
            emailAddress: String,
        ): AuthorizationIntentResult

        suspend fun getAuthorizationResponse(intent: OAuthIntent): OAuthAuthorizationResponse?
        suspend fun getAuthorizationException(intent: OAuthIntent): OAuthAuthorizationException?

        suspend fun getExchangeToken(response: OAuthAuthorizationResponse): AuthorizationResult
    }

    fun interface AuthorizationStateRepository {
        fun isAuthorized(authorizationState: AuthorizationState): Boolean
    }
}
