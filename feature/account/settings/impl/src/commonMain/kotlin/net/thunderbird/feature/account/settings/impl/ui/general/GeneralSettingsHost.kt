package net.thunderbird.feature.account.settings.impl.ui.general

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.thunderbird.core.ui.contract.mvi.observe
import net.thunderbird.core.ui.setting.SettingViewProvider
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.settings.impl.ui.general.GeneralSettingsContract.Effect
import net.thunderbird.feature.account.settings.impl.ui.general.GeneralSettingsContract.Event
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/**
 * Platform neutral host for the general account settings screen.
 *
 * The Android app wraps the same content in `GeneralSettingsScreen` with Android specific effects. Other
 * platforms supply the effects as callbacks.
 *
 * @param onManageFolders Called when the user selects the folder settings entry.
 * @param onCopyAccountId Called with the account id when the user taps the account id entry.
 * @param onPickAvatarImage Called when the user asks to pick an avatar image. Platforms without a picker can
 *  leave the default, which ignores the request.
 */
@Composable
fun AccountGeneralSettingsHost(
    accountId: AccountId,
    onBack: () -> Unit,
    onManageFolders: () -> Unit,
    onCopyAccountId: (String) -> Unit,
    modifier: Modifier = Modifier,
    onPickAvatarImage: () -> Unit = {},
) {
    val viewModel = koinViewModel<GeneralSettingsViewModel> { parametersOf(accountId) }
    val provider: SettingViewProvider = koinInject()
    val builder: GeneralSettingsContract.SettingsBuilder = koinInject()

    val (state, dispatch) = viewModel.observe { effect ->
        when (effect) {
            is Effect.NavigateBack -> onBack()
            is Effect.OpenAvatarImagePicker -> onPickAvatarImage()
            is Effect.OpenManageFolders -> onManageFolders()
            is Effect.CopyAccountId -> onCopyAccountId(effect.accountId)
        }
    }

    GeneralSettingsContent(
        accountId = accountId,
        state = state.value,
        onEvent = { event: Event -> dispatch(event) },
        provider = provider,
        builder = builder,
        modifier = modifier,
    )
}
