package app.k9mail.feature.onboarding.permissions.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import app.k9mail.feature.onboarding.permissions.ui.PermissionsContract.Effect
import app.k9mail.feature.onboarding.permissions.ui.PermissionsContract.Event
import net.thunderbird.core.common.provider.BrandNameProvider
import net.thunderbird.core.ui.contract.mvi.observe

/**
 * Desktop has no runtime permissions, so there is nothing to request: the permission effects are ignored.
 */
@Composable
actual fun PermissionsScreen(
    viewModel: PermissionsContract.ViewModel,
    brandNameProvider: BrandNameProvider,
    onNext: () -> Unit,
) {
    val (state, dispatch) = viewModel.observe { effect ->
        when (effect) {
            Effect.RequestContactsPermission -> Unit
            Effect.RequestNotificationsPermission -> Unit
            Effect.NavigateNext -> onNext()
        }
    }

    LaunchedEffect(key1 = Unit) {
        dispatch(Event.LoadPermissionState)
    }

    PermissionsContent(
        state = state.value,
        onEvent = dispatch,
        brandName = brandNameProvider.brandName,
    )
}
