package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.runtime.Composable
import app.k9mail.feature.onboarding.migration.api.OnboardingMigrationManager

internal object UtOnboardingMigrationManager : OnboardingMigrationManager {
    override fun isFeatureIncluded(): Boolean = false

    @Composable
    override fun OnboardingMigrationScreen(
        onQrCodeScan: () -> Unit,
        onThundermailClick: () -> Unit,
        onAddAccount: () -> Unit,
        onImport: () -> Unit,
    ) = Unit
}
