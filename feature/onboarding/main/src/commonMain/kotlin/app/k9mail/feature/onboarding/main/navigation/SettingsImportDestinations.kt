package app.k9mail.feature.onboarding.main.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder

/**
 * Whether the settings import screens are available on this platform.
 * When false, the import actions in the onboarding flow do nothing.
 */
internal expect val isSettingsImportAvailable: Boolean

/**
 * Registers the settings import destinations ([NESTED_NAVIGATION_ROUTE_SETTINGS_IMPORT] and
 * [NESTED_NAVIGATION_ROUTE_SETTINGS_IMPORT_QR_CODE]) in the onboarding nav graph.
 */
internal expect fun NavGraphBuilder.settingsImportDestinations(
    navController: NavController,
    onImportSuccess: () -> Unit,
)
