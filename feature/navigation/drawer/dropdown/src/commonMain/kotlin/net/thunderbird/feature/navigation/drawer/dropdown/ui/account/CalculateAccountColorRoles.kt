package net.thunderbird.feature.navigation.drawer.dropdown.ui.account

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import net.thunderbird.components.ui.bolt.theme.ColorRoles

/**
 * Calculates the color roles for the given account color.
 *
 * This function is used to derive the color roles for an account based on its color and
 * use remember to avoid unnecessary recomputations.
 *
 * Android uses Material Colors; desktop derives the roles with a simple luminance based scheme.
 *
 * @param accountColor The color of the account.
 */
@Composable
internal expect fun rememberCalculatedAccountColorRoles(
    accountColor: Color,
): ColorRoles
