package app.k9mail.feature.account.oauth.ui

import app.k9mail.feature.account.common.domain.entity.AuthorizationState
import app.k9mail.feature.account.common.ui.WizardNavigationBarState
import app.k9mail.feature.account.oauth.domain.entity.OAuthIntent
import net.thunderbird.core.ui.contract.mvi.UnidirectionalViewModel

interface AccountOAuthContract {

    interface ViewModel : UnidirectionalViewModel<State, Event, Effect> {
        fun initState(state: State)
    }

    data class State(
        val hostname: String = "",
        val emailAddress: String = "",
        val wizardNavigationBarState: WizardNavigationBarState = WizardNavigationBarState(
            isNextEnabled = false,
        ),
        val isGoogleSignIn: Boolean = false,
        val error: Error? = null,
        val isLoading: Boolean = false,
    )

    sealed interface Event {
        data class OnOAuthResult(
            val resultCode: Int,
            val data: OAuthIntent?,
        ) : Event

        object SignInClicked : Event
        object OnBackClicked : Event
        object OnRetryClicked : Event
    }

    sealed interface Effect {
        data class LaunchOAuth(
            val intent: OAuthIntent,
        ) : Effect

        data class NavigateNext(
            val state: AuthorizationState,
        ) : Effect
        object NavigateBack : Effect
    }

    sealed interface Error {
        object NotSupported : Error
        object Canceled : Error

        object BrowserNotAvailable : Error
        data class Unknown(val error: Exception) : Error
    }
}
