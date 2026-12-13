package net.thunderbird.feature.navigation.drawer.dropdown.ui.account

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import net.thunderbird.components.ui.bolt.theme.ColorRoles

private const val CONTAINER_TINT = 0.75f
private const val ON_CONTAINER_SHADE = 0.65f
private const val LUMINANCE_THRESHOLD = 0.5f

@Composable
internal actual fun rememberCalculatedAccountColorRoles(
    accountColor: Color,
): ColorRoles = remember(accountColor) {
    ColorRoles(
        accent = accountColor,
        onAccent = if (accountColor.luminance() > LUMINANCE_THRESHOLD) Color.Black else Color.White,
        accentContainer = lerp(accountColor, Color.White, CONTAINER_TINT),
        onAccentContainer = lerp(accountColor, Color.Black, ON_CONTAINER_SHADE),
    )
}
