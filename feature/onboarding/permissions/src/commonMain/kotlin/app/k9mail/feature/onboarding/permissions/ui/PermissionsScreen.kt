package app.k9mail.feature.onboarding.permissions.ui

import androidx.compose.runtime.Composable
import net.thunderbird.core.common.provider.BrandNameProvider
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@Composable
expect fun PermissionsScreen(
    viewModel: PermissionsContract.ViewModel = koinViewModel<PermissionsViewModel>(),
    brandNameProvider: BrandNameProvider = koinInject(),
    onNext: () -> Unit,
)
