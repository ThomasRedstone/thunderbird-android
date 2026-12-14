package app.k9mail.feature.account.oauth

import app.k9mail.feature.account.common.domain.entity.AuthorizationState
import app.k9mail.feature.account.oauth.domain.entity.OAuthSignInOutcome
import net.thunderbird.core.common.oauth.OAuthConfiguration

/**
 * The desktop host's browser sign-in. Bind one in Koin to enable OAuth in the setup wizard; without one every
 * server is reported as not supported.
 *
 * [signIn] runs the whole browser round trip and token exchange. Cancelling its coroutine must abandon the attempt.
 * [configuration]'s redirect URI is a placeholder: the host chooses its own callback.
 */
interface OAuthSignInHost {
    suspend fun signIn(configuration: OAuthConfiguration, emailAddress: String): OAuthSignInOutcome

    /** True while [state] still names a usable grant from [signIn]. */
    fun isAuthorized(state: AuthorizationState): Boolean
}
