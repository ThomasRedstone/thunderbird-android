package app.k9mail.feature.account.oauth.domain.entity

import app.k9mail.feature.account.common.domain.entity.AuthorizationState
import net.thunderbird.core.common.oauth.OAuthConfiguration

/**
 * A sign-in request for the bound [app.k9mail.feature.account.oauth.OAuthSignInHost], or, once the launcher has run
 * it, the request together with its [outcome].
 */
actual class OAuthIntent internal constructor(
    internal val configuration: OAuthConfiguration,
    internal val emailAddress: String,
    internal val signIn: suspend () -> OAuthSignInOutcome,
    internal val outcome: OAuthSignInOutcome? = null,
) {
    internal fun withOutcome(outcome: OAuthSignInOutcome) = OAuthIntent(configuration, emailAddress, signIn, outcome)

    override fun toString(): String = "OAuthIntent(redacted)"
}

/** The host's opaque handle to a completed grant; the wizard stores it as the account's authorization state. */
actual class OAuthAuthorizationResponse internal constructor(internal val state: AuthorizationState)

actual class OAuthAuthorizationException(message: String? = null, cause: Throwable? = null) : Exception(message, cause)

actual class OAuthLaunchException(message: String? = null) : RuntimeException(message)

/** What a host-run sign-in ended with. */
sealed interface OAuthSignInOutcome {
    /** [state] is an opaque handle the host resolves later; it must never carry a token. */
    class Authorized(val state: AuthorizationState) : OAuthSignInOutcome {
        override fun toString(): String = "Authorized(redacted)"
    }

    data object Canceled : OAuthSignInOutcome

    data object BrowserNotAvailable : OAuthSignInOutcome

    class Failed(val error: Exception) : OAuthSignInOutcome
}
