package net.thunderbird.feature.navigation.drawer.dropdown.ui

import androidx.compose.runtime.Composable

/**
 * Desktop has no system-wide animator scale setting; animations are always enabled.
 */
@Composable
internal actual fun areSystemAnimationsEnabled(): Boolean = true
