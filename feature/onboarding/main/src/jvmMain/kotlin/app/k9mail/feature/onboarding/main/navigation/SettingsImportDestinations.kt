package app.k9mail.feature.onboarding.main.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder

// Settings import is Android-only; on desktop the import actions are no-ops.
internal actual val isSettingsImportAvailable: Boolean = false

@Suppress("UNUSED_PARAMETER")
internal actual fun NavGraphBuilder.settingsImportDestinations(
    navController: NavController,
    onImportSuccess: () -> Unit,
) {
    // No settings import destinations on desktop.
}
