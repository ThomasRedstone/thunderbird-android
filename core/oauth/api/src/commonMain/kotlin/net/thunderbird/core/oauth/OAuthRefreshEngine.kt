package net.thunderbird.core.oauth

/** Storage and token endpoint access for one grant. */
interface OAuthTokenSource<S : OAuthTokenState> {
    /** The stored state, or `null` if none exists (the user has to sign in). */
    suspend fun read(): S?

    /** Persist [state]. If this throws, the engine keeps [state] and writes it again before anything else happens. */
    suspend fun write(state: S)

    /**
     * Run the refresh request for [current], which has a refresh token. Returns the complete replacement state
     * (a rotated refresh token included). Throw [OAuthRefreshException] to classify a failure; other exceptions
     * pass through the engine untouched. Must not write.
     */
    suspend fun refresh(current: S): S
}

/**
 * Hands out access tokens that are fresh, with one refresh request however many callers ask at once.
 *
 * Failure rules: on any failure the stored state stays exactly as it was. A rotated refresh token that could not be
 * written is kept in memory and written first on the next call; it is never returned before it is stored, and the
 * old refresh token is never used again once a replacement exists. A refresh token the server rejected with
 * [OAuthRefreshFailure.REAUTH_REQUIRED] is not sent again until [replace] stores a new grant; the tokens stay in
 * the source for the caller to deal with explicitly.
 */
interface OAuthRefreshEngine<S : OAuthTokenState> {
    /** True while a refreshed state is waiting for a successful [OAuthTokenSource.write]. */
    val hasPendingWrite: Boolean

    /**
     * Returns a state whose access token is valid for longer than the expiry margin, refreshing if needed or if
     * [forceRefresh] is set.
     *
     * @throws OAuthRefreshException with [OAuthRefreshFailure.REAUTH_REQUIRED] if nothing is stored or a refresh is
     * needed and there is no refresh token.
     */
    suspend fun freshState(source: OAuthTokenSource<S>, forceRefresh: Boolean = false): S

    /** Store a state obtained elsewhere, e.g. from a completed sign-in. */
    suspend fun replace(source: OAuthTokenSource<S>, state: S)

    /** Read the stored state, apply [transform] and store the result if it is not `null`. */
    suspend fun update(source: OAuthTokenSource<S>, transform: (S) -> S?)

    /**
     * Forget a state waiting for a write, e.g. because the grant it belonged to was replaced or removed, then run
     * [thenRun] before any other call can get in.
     */
    suspend fun discardPendingWrite(thenRun: suspend () -> Unit = {})
}

class OAuthRefreshOptions(
    /** A token that expires within this many milliseconds is refreshed. AppAuth uses 60 seconds. */
    val expiryMarginMillis: Long = DEFAULT_EXPIRY_MARGIN_MILLIS,
    val nowMillis: () -> Long,
    /** If a write throws something this accepts, the pending state is dropped instead of retried. */
    val discardPendingOn: (Throwable) -> Boolean = { false },
) {
    companion object {
        const val DEFAULT_EXPIRY_MARGIN_MILLIS = 60_000L
    }
}

interface OAuthRefreshEngineFactory {
    fun <S : OAuthTokenState> create(options: OAuthRefreshOptions): OAuthRefreshEngine<S>
}
