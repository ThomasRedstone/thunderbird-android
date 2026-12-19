package net.thunderbird.core.oauth

/**
 * The part of a stored OAuth grant the refresh engine needs to see. Implementations keep any other fields (scopes,
 * identity, the AppAuth `AuthState`, ...) and must not expose token values through `toString`.
 */
interface OAuthTokenState {
    val accessToken: String?
    val refreshToken: String?

    /** Absolute expiry of [accessToken] in epoch milliseconds, or `null` if the server did not report one. */
    val expiresAtMillis: Long?
}
