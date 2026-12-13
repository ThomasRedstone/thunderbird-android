package app.k9mail.feature.account.oauth.domain.entity

sealed interface AuthorizationIntentResult {
    object NotSupported : AuthorizationIntentResult
    object BrowserNotAvailable : AuthorizationIntentResult

    data class Success(
        val intent: OAuthIntent,
    ) : AuthorizationIntentResult
}
