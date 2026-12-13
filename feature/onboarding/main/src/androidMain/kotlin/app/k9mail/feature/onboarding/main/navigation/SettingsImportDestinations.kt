package app.k9mail.feature.onboarding.main.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import app.k9mail.feature.settings.import.ui.SettingsImportAction
import app.k9mail.feature.settings.import.ui.SettingsImportScreen

internal actual val isSettingsImportAvailable: Boolean = true

internal actual fun NavGraphBuilder.settingsImportDestinations(
    navController: NavController,
    onImportSuccess: () -> Unit,
) {
    composable(route = NESTED_NAVIGATION_ROUTE_SETTINGS_IMPORT) {
        SettingsImportScreen(
            action = SettingsImportAction.Overview,
            onImportSuccess = onImportSuccess,
            onBack = { navController.popBackStack() },
        )
    }

    composable(route = NESTED_NAVIGATION_ROUTE_SETTINGS_IMPORT_QR_CODE) {
        SettingsImportScreen(
            action = SettingsImportAction.ScanQrCode,
            onImportSuccess = onImportSuccess,
            onBack = { navController.popBackStack() },
        )
    }
}
