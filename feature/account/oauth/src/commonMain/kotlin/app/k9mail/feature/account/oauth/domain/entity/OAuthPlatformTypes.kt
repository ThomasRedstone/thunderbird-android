package app.k9mail.feature.account.oauth.domain.entity

/**
 * The platform's way of handing an OAuth request to a browser and getting the answer back.
 *
 * Android: [android.content.Intent]. Desktop: unsupported, see the jvmMain actual.
 */
expect class OAuthIntent

/**
 * The platform's authorization response. Android: AppAuth's `AuthorizationResponse`.
 */
expect class OAuthAuthorizationResponse

/**
 * The platform's authorization error. Android: AppAuth's `AuthorizationException`.
 */
expect class OAuthAuthorizationException : Exception

/**
 * Thrown when no browser is available to handle the OAuth request. Android: `ActivityNotFoundException`.
 */
expect class OAuthLaunchException : RuntimeException
