package app.k9mail.feature.account.oauth.data

import app.k9mail.feature.account.common.domain.entity.AuthorizationState
import app.k9mail.feature.account.oauth.OAuthSignInHost
import app.k9mail.feature.account.oauth.domain.entity.AuthorizationIntentResult
import app.k9mail.feature.account.oauth.domain.entity.AuthorizationResult
import app.k9mail.feature.account.oauth.domain.entity.OAuthSignInOutcome
import app.k9mail.feature.account.oauth.domain.usecase.FinishOAuthSignIn
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isTrue
import kotlinx.coroutines.runBlocking
import net.thunderbird.core.common.oauth.OAuthConfiguration
import org.junit.Test

class HostAuthorizationRepositoryTest {
    private val configuration = OAuthConfiguration(
        "client",
        listOf("mail"),
        "https://login.example.invalid/auth",
        "https://login.example.invalid/token",
        "http://127.0.0.1/oauth2/callback",
    )

    @Test
    fun `without a host every server is not supported`() {
        val testSubject = UnsupportedAuthorizationRepository()
        assertThat(testSubject.getAuthorizationRequestIntent(configuration, "a@example.invalid"))
            .isEqualTo(AuthorizationIntentResult.NotSupported)
        assertThat(UnsupportedAuthorizationStateRepository().isAuthorized(AuthorizationState("x"))).isFalse()
    }

    @Test
    fun `an authorized host sign-in finishes with the host's state`() = runBlocking<Unit> {
        val host = FakeHost(OAuthSignInOutcome.Authorized(AuthorizationState("handle")))
        val testSubject = UnsupportedAuthorizationRepository(host)
        val intent = (
            testSubject.getAuthorizationRequestIntent(configuration, "a@example.invalid")
                as AuthorizationIntentResult.Success
            ).intent
        val outcome = intent.signIn()

        val result = FinishOAuthSignIn(testSubject).execute(intent.withOutcome(outcome))

        assertThat(result).isEqualTo(AuthorizationResult.Success(AuthorizationState("handle")))
        assertThat(host.requested).isEqualTo(configuration to "a@example.invalid")
        assertThat(UnsupportedAuthorizationStateRepository(host).isAuthorized(AuthorizationState("handle"))).isTrue()
    }

    @Test
    fun `failed and browserless sign-ins finish as failures`() = runBlocking<Unit> {
        listOf(OAuthSignInOutcome.Failed(IllegalStateException("no")), OAuthSignInOutcome.BrowserNotAvailable)
            .forEach { outcome ->
                val testSubject = UnsupportedAuthorizationRepository(FakeHost(outcome))
                val intent = (
                    testSubject.getAuthorizationRequestIntent(configuration, "a@example.invalid")
                        as AuthorizationIntentResult.Success
                    ).intent
                assertThat(FinishOAuthSignIn(testSubject).execute(intent.withOutcome(outcome)))
                    .isInstanceOf(AuthorizationResult.Failure::class)
            }
    }

    private class FakeHost(private val outcome: OAuthSignInOutcome) : OAuthSignInHost {
        var requested: Pair<OAuthConfiguration, String>? = null

        override suspend fun signIn(configuration: OAuthConfiguration, emailAddress: String): OAuthSignInOutcome {
            requested = configuration to emailAddress
            return outcome
        }

        override fun isAuthorized(state: AuthorizationState): Boolean =
            (outcome as? OAuthSignInOutcome.Authorized)?.state == state
    }
}
