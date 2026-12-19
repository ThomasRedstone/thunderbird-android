package net.thunderbird.core.oauth

/** Why a refresh did not produce a new token. Whatever the reason, the stored tokens are left untouched. */
enum class OAuthRefreshFailure {
    /** The grant is dead (revoked, `invalid_grant`, no refresh token): the user has to sign in again. */
    REAUTH_REQUIRED,

    /** Network trouble, rate limiting or a server error: try again later, keep the tokens. */
    TRANSIENT,

    /** The server rejected the client or scope configuration. */
    CONFIGURATION,

    /** The token endpoint answered with something that is not a usable token response. */
    INVALID_RESPONSE,
}

/** Thrown by [OAuthTokenSource.refresh] and the engine. The message never contains tokens or addresses. */
class OAuthRefreshException(
    val failure: OAuthRefreshFailure,
    message: String = "OAuth refresh: ${failure.name}",
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * Maps a token endpoint answer to a failure, as the UT token client does: 429 and 5xx are transient,
 * `invalid_grant` needs re-authentication, rejected client or scope is a configuration problem and anything else
 * is an invalid response.
 */
fun classifyTokenEndpointError(httpStatus: Int, oauthError: String?): OAuthRefreshFailure = when {
    httpStatus == HTTP_TOO_MANY_REQUESTS || httpStatus in HTTP_SERVER_ERROR_RANGE -> OAuthRefreshFailure.TRANSIENT
    httpStatus != HTTP_BAD_REQUEST -> OAuthRefreshFailure.INVALID_RESPONSE
    oauthError == "invalid_grant" -> OAuthRefreshFailure.REAUTH_REQUIRED
    oauthError in CONFIGURATION_ERRORS -> OAuthRefreshFailure.CONFIGURATION
    else -> OAuthRefreshFailure.INVALID_RESPONSE
}

private const val HTTP_BAD_REQUEST = 400
private const val HTTP_TOO_MANY_REQUESTS = 429
private const val FIRST_SERVER_ERROR = 500
private const val LAST_SERVER_ERROR = 599
private val HTTP_SERVER_ERROR_RANGE = FIRST_SERVER_ERROR..LAST_SERVER_ERROR
private val CONFIGURATION_ERRORS = setOf("invalid_client", "unauthorized_client", "invalid_scope")
