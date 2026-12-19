package net.thunderbird.core.oauth.internal

import kotlin.concurrent.Volatile
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.thunderbird.core.oauth.OAuthRefreshEngine
import net.thunderbird.core.oauth.OAuthRefreshEngineFactory
import net.thunderbird.core.oauth.OAuthRefreshException
import net.thunderbird.core.oauth.OAuthRefreshFailure
import net.thunderbird.core.oauth.OAuthRefreshOptions
import net.thunderbird.core.oauth.OAuthTokenSource
import net.thunderbird.core.oauth.OAuthTokenState

/**
 * One engine serves one grant. Everything runs under one mutex, so concurrent callers queue behind the first, which
 * does the refresh; the others then read the state it stored and find it fresh. No background scope, no plaintext
 * cache: the only state kept between calls is a refreshed state whose write failed.
 */
class RealOAuthRefreshEngine<S : OAuthTokenState>(private val options: OAuthRefreshOptions) : OAuthRefreshEngine<S> {
    private val mutex = Mutex()
    private var pending: S? = null

    // The refresh token the server declared dead; asking again with it would only repeat the failure.
    private var rejectedRefreshToken: String? = null

    @Volatile
    private var hasPending = false

    override val hasPendingWrite: Boolean get() = hasPending

    override suspend fun freshState(source: OAuthTokenSource<S>, forceRefresh: Boolean): S = mutex.withLock {
        // A state that was just written is newer than anything the source may have read earlier.
        val current = flushPending(source) ?: source.read()
            ?: throw OAuthRefreshException(OAuthRefreshFailure.REAUTH_REQUIRED)
        if (!forceRefresh && isFresh(current)) return@withLock current
        val refreshToken = current.refreshToken
        if (refreshToken == null || refreshToken == rejectedRefreshToken) {
            throw OAuthRefreshException(OAuthRefreshFailure.REAUTH_REQUIRED)
        }
        val replacement = try {
            source.refresh(current)
        } catch (failure: OAuthRefreshException) {
            if (failure.failure == OAuthRefreshFailure.REAUTH_REQUIRED) rejectedRefreshToken = refreshToken
            throw failure
        }
        setPending(replacement)
        flushPending(source)
        replacement
    }

    override suspend fun replace(source: OAuthTokenSource<S>, state: S) {
        mutex.withLock {
            rejectedRefreshToken = null
            setPending(state)
            flushPending(source)
        }
    }

    override suspend fun update(source: OAuthTokenSource<S>, transform: (S) -> S?) {
        mutex.withLock {
            val current = flushPending(source) ?: source.read()
            val replacement = current?.let(transform)
            if (replacement != null) {
                setPending(replacement)
                flushPending(source)
            }
        }
    }

    override suspend fun discardPendingWrite(thenRun: suspend () -> Unit) {
        mutex.withLock {
            setPending(null)
            rejectedRefreshToken = null
            thenRun()
        }
    }

    private fun isFresh(state: S): Boolean {
        val expiresAt = state.expiresAtMillis ?: return state.accessToken != null
        return expiresAt - options.nowMillis() > options.expiryMarginMillis
    }

    private fun setPending(state: S?) {
        pending = state
        hasPending = state != null
    }

    // Once a rotated credential exists its write must finish even if the caller is cancelled.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun flushPending(source: OAuthTokenSource<S>): S? {
        val state = pending ?: return null
        return withContext(NonCancellable) {
            try {
                source.write(state)
                setPending(null)
                state
            } catch (failure: Throwable) {
                if (options.discardPendingOn(failure)) setPending(null)
                throw failure
            }
        }
    }

    override fun toString(): String = "RealOAuthRefreshEngine(redacted)"
}

/** Binding of the engine contract for composition modules. */
class DefaultOAuthRefreshEngineFactory : OAuthRefreshEngineFactory {
    override fun <S : OAuthTokenState> create(options: OAuthRefreshOptions): OAuthRefreshEngine<S> =
        RealOAuthRefreshEngine(options)
}
