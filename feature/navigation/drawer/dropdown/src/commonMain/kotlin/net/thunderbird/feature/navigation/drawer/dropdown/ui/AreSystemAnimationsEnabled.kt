package net.thunderbird.feature.navigation.drawer.dropdown.ui

import androidx.compose.runtime.Composable

/**
 * Whether the platform's animations are enabled (Android: animator duration scale is not 0).
 */
@Composable
internal expect fun areSystemAnimationsEnabled(): Boolean
