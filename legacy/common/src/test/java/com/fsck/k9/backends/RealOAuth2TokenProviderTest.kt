package com.fsck.k9.backends

import android.net.Uri
import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.hasMessage
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNull
import assertk.assertions.prop
import com.fsck.k9.mail.AuthenticationFailedException
import com.fsck.k9.mail.oauth.AuthStateStorage
import java.io.IOException
import net.openid.appauth.AuthState
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationException.AuthorizationRequestErrors
import net.openid.appauth.AuthorizationException.GeneralErrors
import net.openid.appauth.AuthorizationException.TokenRequestErrors
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.GrantTypeValues
import net.openid.appauth.ResponseTypeValues
import net.openid.appauth.TokenRequest
import net.openid.appauth.TokenResponse
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.core.oauth.internal.DefaultOAuthRefreshEngineFactory
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Behaviour of the Android token provider against stored AppAuth `AuthState` JSON. The expected values were taken
 * from the behaviour before the refresh engine was introduced, which called `performActionWithFreshTokens`.
 */
@RunWith(RobolectricTestRunner::class)
class RealOAuth2TokenProviderTest {
    private val now = System.currentTimeMillis()
    private val storage = FakeAuthStateStorage()
    private val performer = FakeTokenRequestPerformer()

    private fun createTestSubject() = RealOAuth2TokenProvider(
        authStateStorage = storage,
        logger = TestLogger(),
        tokenRequestPerformer = performer,
        engineFactory = DefaultOAuthRefreshEngineFactory(),
        nowMillis = { now },
    )

    @Test
    fun `fresh token is returned without a token request and storage is not written`() {
        storage.state = authState(accessToken = "access-1", expiresAt = now + HOUR)
        val stored = storage.state
        val testSubject = createTestSubject()

        val result = testSubject.getToken(TIMEOUT)

        assertThat(result).isEqualTo("access-1")
        assertThat(performer.requests).isEqualTo(0)
        assertThat(storage.state).isEqualTo(stored)
        assertThat(storage.writes).isEqualTo(0)
    }

    @Test
    fun `token expiring within a minute is refreshed`() {
        storage.state = authState(accessToken = "access-1", expiresAt = now + 30_000)
        val testSubject = createTestSubject()

        val result = testSubject.getToken(TIMEOUT)

        assertThat(result).isEqualTo("access-2")
        assertThat(performer.requests).isEqualTo(1)
    }

    @Test
    fun `token expiring in over a minute is not refreshed`() {
        storage.state = authState(accessToken = "access-1", expiresAt = now + 90_000)
        val testSubject = createTestSubject()

        testSubject.getToken(TIMEOUT)

        assertThat(performer.requests).isEqualTo(0)
    }

    @Test
    fun `refreshed state is stored as the same AuthState JSON AppAuth produces`() {
        val original = authState(accessToken = "access-1", expiresAt = now - HOUR)
        storage.state = original
        val testSubject = createTestSubject()
        val expected = AuthState.jsonDeserialize(original).also { baseline ->
            baseline.update(performer.responseFor(baseline.createTokenRefreshRequest(), accessToken = "access-2"), null)
        }.jsonSerializeString()

        testSubject.getToken(TIMEOUT)

        assertThat(storage.state).isEqualTo(expected)
        assertThat(AuthState.jsonDeserialize(storage.state!!).refreshToken).isEqualTo("refresh-2")
        assertThat(storage.writes).isEqualTo(1)
    }

    @Test
    fun `refresh request carries the stored refresh token`() {
        storage.state = authState(accessToken = "access-1", expiresAt = now - HOUR)
        val testSubject = createTestSubject()

        testSubject.getToken(TIMEOUT)

        assertThat(performer.lastRequest?.refreshToken).isEqualTo("refresh-1")
        assertThat(performer.lastRequest?.grantType).isEqualTo(GrantTypeValues.REFRESH_TOKEN)
    }

    @Test
    fun `invalidated token is refreshed once even if it has not expired`() {
        storage.state = authState(accessToken = "access-1", expiresAt = now + HOUR)
        val testSubject = createTestSubject()
        testSubject.invalidateToken()

        val first = testSubject.getToken(TIMEOUT)
        val second = testSubject.getToken(TIMEOUT)

        assertThat(first).isEqualTo("access-2")
        assertThat(second).isEqualTo("access-2")
        assertThat(performer.requests).isEqualTo(1)
    }

    @Test
    fun `invalidation stays requested while the refresh fails`() {
        storage.state = authState(accessToken = "access-1", expiresAt = now + HOUR)
        val testSubject = createTestSubject()
        testSubject.invalidateToken()
        performer.exception = GeneralErrors.NETWORK_ERROR
        runCatching { testSubject.getToken(TIMEOUT) }
        performer.exception = null

        val result = testSubject.getToken(TIMEOUT)

        assertThat(result).isEqualTo("access-3")
        assertThat(performer.requests).isEqualTo(2)
    }

    @Test
    fun `network and server errors throw IOException and keep the stored state`() {
        listOf(
            GeneralErrors.NETWORK_ERROR,
            GeneralErrors.SERVER_ERROR,
            AuthorizationRequestErrors.SERVER_ERROR,
            AuthorizationRequestErrors.TEMPORARILY_UNAVAILABLE,
        ).forEach { error ->
            storage.state = authState(accessToken = "access-1", expiresAt = now - HOUR)
            val stored = storage.state
            performer.exception = error
            val testSubject = createTestSubject()

            assertFailure { testSubject.getToken(TIMEOUT) }.isInstanceOf<IOException>()

            assertThat(storage.state).isEqualTo(stored)
        }
    }

    @Test
    fun `invalid_grant clears the state and reports the server error`() {
        storage.state = authState(accessToken = "access-1", expiresAt = now - HOUR)
        performer.exception = TokenRequestErrors.INVALID_GRANT
        val testSubject = createTestSubject()

        assertFailure { testSubject.getToken(TIMEOUT) }
            .isInstanceOf<AuthenticationFailedException>()
            .prop(AuthenticationFailedException::messageFromServer)
            .isEqualTo("invalid_grant")

        assertThat(storage.state).isNull()
    }

    @Test
    fun `expired token without refresh token clears the state`() {
        storage.state = authState(accessToken = "access-1", expiresAt = now - HOUR, refreshToken = null)
        val testSubject = createTestSubject()

        assertFailure { testSubject.getToken(TIMEOUT) }.isInstanceOf<AuthenticationFailedException>()

        assertThat(performer.requests).isEqualTo(0)
        assertThat(storage.state).isNull()
    }

    @Test
    fun `unexpected exception while refreshing clears the state`() {
        storage.state = authState(accessToken = "access-1", expiresAt = now - HOUR)
        performer.throwable = IllegalStateException("boom")
        val testSubject = createTestSubject()

        assertFailure { testSubject.getToken(TIMEOUT) }.isInstanceOf<AuthenticationFailedException>()

        assertThat(storage.state).isNull()
    }

    @Test
    fun `no stored state means login required`() {
        storage.state = null
        val testSubject = createTestSubject()

        assertFailure { testSubject.getToken(TIMEOUT) }
            .isInstanceOf<AuthenticationFailedException>()
            .hasMessage("Login required")
    }

    @Test
    fun `timeout fails the call and keeps the stored state`() {
        storage.state = authState(accessToken = "access-1", expiresAt = now - HOUR)
        val stored = storage.state
        performer.neverAnswer = true
        val testSubject = createTestSubject()

        assertFailure { testSubject.getToken(timeoutMillis = 50) }
            .isInstanceOf<AuthenticationFailedException>()

        assertThat(storage.state).isEqualTo(stored)
    }

    @Test
    fun `storage write failure keeps the rotated refresh token for the next call`() {
        storage.state = authState(accessToken = "access-1", expiresAt = now - HOUR)
        storage.failNextWrite = true
        val testSubject = createTestSubject()
        runCatching { testSubject.getToken(TIMEOUT) }

        val result = testSubject.getToken(TIMEOUT)

        assertThat(result).isEqualTo("access-2")
        assertThat(performer.requests).isEqualTo(1)
        assertThat(AuthState.jsonDeserialize(storage.state!!).refreshToken).isEqualTo("refresh-2")
    }

    @Test
    fun `usernames throw when no state is stored`() {
        storage.state = null
        val testSubject = createTestSubject()

        assertFailure { testSubject.usernames }.isInstanceOf<AuthenticationFailedException>()
    }

    private fun authState(accessToken: String, expiresAt: Long, refreshToken: String? = "refresh-1"): String {
        val configuration = AuthorizationServiceConfiguration(
            Uri.parse("https://example.com/auth"),
            Uri.parse("https://example.com/token"),
        )
        val authorizationRequest = AuthorizationRequest.Builder(
            configuration,
            "client-id",
            ResponseTypeValues.CODE,
            Uri.parse("app:/redirect"),
        ).build()
        val authorizationResponse = AuthorizationResponse.Builder(authorizationRequest)
            .setAuthorizationCode("code")
            .setState(authorizationRequest.state)
            .build()
        val request = authorizationResponse.createTokenExchangeRequest()
        val response = TokenResponse.Builder(request)
            .setAccessToken(accessToken)
            .setRefreshToken(refreshToken)
            .setAccessTokenExpirationTime(expiresAt)
            .setTokenType("Bearer")
            .build()
        return AuthState(authorizationResponse, null).apply { update(response, null) }.jsonSerializeString()
    }

    private inner class FakeTokenRequestPerformer : TokenRequestPerformer {
        var requests = 0
        var lastRequest: TokenRequest? = null
        var exception: AuthorizationException? = null
        var throwable: Throwable? = null
        var neverAnswer = false

        override fun perform(
            request: TokenRequest,
            clientAuthentication: net.openid.appauth.ClientAuthentication,
            callback: (TokenResponse?, AuthorizationException?) -> Unit,
        ) {
            requests++
            lastRequest = request
            throwable?.let { throw it }
            if (neverAnswer) return
            val failure = exception
            if (failure != null) {
                callback(null, failure)
            } else {
                callback(responseFor(request, accessToken = "access-${requests + 1}"), null)
            }
        }

        fun responseFor(request: TokenRequest, accessToken: String): TokenResponse =
            TokenResponse.Builder(request)
                .setAccessToken(accessToken)
                .setRefreshToken("refresh-2")
                .setAccessTokenExpirationTime(now + HOUR)
                .setTokenType("Bearer")
                .build()
    }

    private class FakeAuthStateStorage : AuthStateStorage {
        var state: String? = null
        var writes = 0
        var failNextWrite = false

        override fun getAuthorizationState() = state

        override fun updateAuthorizationState(authorizationState: String?) {
            if (failNextWrite && authorizationState != null) {
                failNextWrite = false
                throw IllegalStateException("storage down")
            }
            writes++
            state = authorizationState
        }
    }

    private companion object {
        const val HOUR = 3_600_000L
        const val TIMEOUT = 5_000L
    }
}
