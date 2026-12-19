package net.thunderbird.core.oauth.internal

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.hasSize
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import assertk.assertions.isTrue
import assertk.assertions.prop
import kotlin.test.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import net.thunderbird.core.oauth.OAuthRefreshException
import net.thunderbird.core.oauth.OAuthRefreshFailure
import net.thunderbird.core.oauth.OAuthRefreshOptions
import net.thunderbird.core.oauth.OAuthTokenSource
import net.thunderbird.core.oauth.OAuthTokenState

class RealOAuthRefreshEngineTest {
    private var now = 1_000_000L
    private val testSubject = RealOAuthRefreshEngine<FakeState>(OAuthRefreshOptions(nowMillis = { now }))
    private val source = FakeSource(FakeState("old", "refresh-1", now + 3_600_000))

    @Test
    fun `fresh token is returned without a request`() = runTest {
        val result = testSubject.freshState(source)

        assertThat(result.accessToken).isEqualTo("old")
        assertThat(source.refreshCalls).isEqualTo(0)
        assertThat(source.writes).hasSize(0)
    }

    @Test
    fun `token inside the expiry margin is refreshed and stored before it is returned`() = runTest {
        source.stored = FakeState("old", "refresh-1", now + 59_000)

        val result = testSubject.freshState(source)

        assertThat(result.accessToken).isEqualTo("new-1")
        assertThat(source.stored).isEqualTo(result)
        assertThat(source.refreshCalls).isEqualTo(1)
    }

    @Test
    fun `token just outside the expiry margin is not refreshed`() = runTest {
        source.stored = FakeState("old", "refresh-1", now + 60_001)

        testSubject.freshState(source)

        assertThat(source.refreshCalls).isEqualTo(0)
    }

    @Test
    fun `state without expiry is fresh while it has an access token`() = runTest {
        source.stored = FakeState("old", "refresh-1", null)

        val result = testSubject.freshState(source)

        assertThat(result.accessToken).isEqualTo("old")
        assertThat(source.refreshCalls).isEqualTo(0)
    }

    @Test
    fun `forced refresh refreshes a fresh token`() = runTest {
        val result = testSubject.freshState(source, forceRefresh = true)

        assertThat(result.accessToken).isEqualTo("new-1")
    }

    @Test
    fun `rotated refresh token is stored`() = runTest {
        source.stored = FakeState("old", "refresh-1", now - 1)

        testSubject.freshState(source)

        assertThat(source.stored?.refreshToken).isEqualTo("refresh-2")
    }

    @Test
    fun `concurrent callers share one refresh request`() = runTest {
        source.stored = FakeState("old", "refresh-1", now - 1)
        source.gate = CompletableDeferred()

        val callers = List(5) { async { testSubject.freshState(source).accessToken } }
        testScheduler.runCurrent()
        source.gate!!.complete(Unit)
        val tokens = callers.awaitAll()

        assertThat(source.refreshCalls).isEqualTo(1)
        assertThat(tokens.toSet()).isEqualTo(setOf("new-1"))
    }

    @Test
    fun `invalid_grant needs re-authentication and keeps the tokens`() = runTest {
        val original = FakeState("old", "refresh-1", now - 1)
        source.stored = original
        source.failure = OAuthRefreshException(OAuthRefreshFailure.REAUTH_REQUIRED)

        assertFailure { testSubject.freshState(source) }
            .isInstanceOf<OAuthRefreshException>()
            .prop(OAuthRefreshException::failure)
            .isEqualTo(OAuthRefreshFailure.REAUTH_REQUIRED)
        assertThat(source.stored).isEqualTo(original)
        assertThat(source.writes).hasSize(0)
    }

    @Test
    fun `network error is surfaced and keeps the tokens`() = runTest {
        val original = FakeState("old", "refresh-1", now - 1)
        source.stored = original
        source.failure = OAuthRefreshException(OAuthRefreshFailure.TRANSIENT)

        assertFailure { testSubject.freshState(source) }
            .isInstanceOf<OAuthRefreshException>()
            .prop(OAuthRefreshException::failure)
            .isEqualTo(OAuthRefreshFailure.TRANSIENT)
        assertThat(source.stored).isEqualTo(original)
    }

    @Test
    fun `a rejected refresh token is not sent again until a new grant is stored`() = runTest {
        source.stored = FakeState("old", "refresh-1", now - 1)
        source.failure = OAuthRefreshException(OAuthRefreshFailure.REAUTH_REQUIRED)
        repeat(2) { runCatching { testSubject.freshState(source) } }
        assertThat(source.refreshCalls).isEqualTo(1)

        source.failure = null
        testSubject.replace(source, FakeState("signed-in", "refresh-9", now - 1))
        val result = testSubject.freshState(source)

        assertThat(result.accessToken).isEqualTo("new-2")
    }

    @Test
    fun `a failed refresh does not poison the next attempt`() = runTest {
        source.stored = FakeState("old", "refresh-1", now - 1)
        source.failure = OAuthRefreshException(OAuthRefreshFailure.TRANSIENT)
        runCatching { testSubject.freshState(source) }
        source.failure = null

        val result = testSubject.freshState(source)

        assertThat(result.accessToken).isEqualTo("new-2")
    }

    @Test
    fun `unexpected exceptions pass through and keep the tokens`() = runTest {
        val original = FakeState("old", "refresh-1", now - 1)
        source.stored = original
        source.failure = IllegalStateException("boom")

        assertFailure { testSubject.freshState(source) }.isInstanceOf<IllegalStateException>()
        assertThat(source.stored).isEqualTo(original)
    }

    @Test
    fun `nothing stored needs re-authentication`() = runTest {
        source.stored = null

        assertFailure { testSubject.freshState(source) }
            .isInstanceOf<OAuthRefreshException>()
            .prop(OAuthRefreshException::failure)
            .isEqualTo(OAuthRefreshFailure.REAUTH_REQUIRED)
    }

    @Test
    fun `expired token without refresh token needs re-authentication and is not requested`() = runTest {
        source.stored = FakeState("old", null, now - 1)

        assertFailure { testSubject.freshState(source) }
            .isInstanceOf<OAuthRefreshException>()
            .prop(OAuthRefreshException::failure)
            .isEqualTo(OAuthRefreshFailure.REAUTH_REQUIRED)
        assertThat(source.refreshCalls).isEqualTo(0)
    }

    @Test
    fun `refreshed state whose write failed is written first next time and the old refresh token is not reused`() =
        runTest {
            source.stored = FakeState("old", "refresh-1", now - 1)
            source.writeFailure = java.io.IOException("keyring down")
            runCatching { testSubject.freshState(source) }
            assertThat(testSubject.hasPendingWrite).isTrue()
            source.writeFailure = null

            val result = testSubject.freshState(source)

            assertThat(result.accessToken).isEqualTo("new-1")
            assertThat(source.refreshCalls).isEqualTo(1)
            assertThat(source.stored?.refreshToken).isEqualTo("refresh-2")
            assertThat(testSubject.hasPendingWrite).isFalse()
        }

    @Test
    fun `retried write is used even if the source still reads the old state`() = runTest {
        source.stored = FakeState("old", "refresh-1", now - 1)
        source.writeFailure = java.io.IOException("keyring down")
        runCatching { testSubject.freshState(source) }
        source.writeFailure = null
        source.readSnapshot = FakeState("old", "refresh-1", now - 1)

        val result = testSubject.freshState(source)

        assertThat(result.accessToken).isEqualTo("new-1")
        assertThat(source.refreshCalls).isEqualTo(1)
    }

    @Test
    fun `pending state is dropped when the write error is one the caller marks terminal`() = runTest {
        val engine = RealOAuthRefreshEngine<FakeState>(
            OAuthRefreshOptions(nowMillis = { now }, discardPendingOn = { it is IllegalArgumentException }),
        )
        source.stored = FakeState("old", "refresh-1", now - 1)
        source.writeFailure = IllegalArgumentException("stale grant")

        runCatching { engine.freshState(source) }

        assertThat(engine.hasPendingWrite).isFalse()
    }

    @Test
    fun `update stores the transformed state and skips a null result`() = runTest {
        testSubject.update(source) { it.copy(expiresAtMillis = 0) }
        assertThat(source.stored?.expiresAtMillis).isEqualTo(0L)

        testSubject.update(source) { null }
        assertThat(source.writes).hasSize(1)
    }

    @Test
    fun `update with nothing stored writes nothing`() = runTest {
        source.stored = null

        testSubject.update(source) { it }

        assertThat(source.stored).isNull()
    }

    @Test
    fun `replace stores a state from a completed sign-in`() = runTest {
        testSubject.replace(source, FakeState("signed-in", "refresh-x", now + 1))

        assertThat(source.stored?.accessToken).isEqualTo("signed-in")
    }

    private data class FakeState(
        override val accessToken: String?,
        override val refreshToken: String?,
        override val expiresAtMillis: Long?,
    ) : OAuthTokenState {
        override fun toString() = "FakeState(redacted)"
    }

    private inner class FakeSource(var stored: FakeState?) : OAuthTokenSource<FakeState> {
        var refreshCalls = 0
        val writes = mutableListOf<FakeState>()
        var failure: Throwable? = null
        var writeFailure: Throwable? = null
        var gate: CompletableDeferred<Unit>? = null

        var readSnapshot: FakeState? = null

        override suspend fun read() = readSnapshot ?: stored

        override suspend fun write(state: FakeState) {
            writeFailure?.let { throw it }
            writes += state
            stored = state
        }

        override suspend fun refresh(current: FakeState): FakeState {
            refreshCalls++
            gate?.await()
            failure?.let { throw it }
            return FakeState("new-$refreshCalls", "refresh-${refreshCalls + 1}", now + 3_600_000)
        }
    }
}
