package net.thunderbird.feature.navigation.drawer.dropdown.ui.account

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import net.thunderbird.components.ui.bolt.theme.BoltTheme

/**
 * Calculates the account color based on the provided account color and surface color.
 *
 * If the account color is unspecified, it returns the fallback color.
 * Otherwise, it harmonizes the account color with the surface color.
 *
 * Android harmonizes with Material Colors; desktop returns the account color unchanged.
 *
 * @param accountColor The color of the account.
 * @param fallbackColor The fallback color to use if the account color is unspecified.
 */
@Composable
internal expect fun rememberCalculatedAccountColor(
    accountColor: Color,
    fallbackColor: Color = BoltTheme.colors.primary,
): Color
