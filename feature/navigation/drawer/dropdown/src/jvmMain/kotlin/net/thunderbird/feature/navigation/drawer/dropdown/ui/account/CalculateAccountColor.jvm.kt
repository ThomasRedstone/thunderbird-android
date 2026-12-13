package net.thunderbird.feature.navigation.drawer.dropdown.ui.account

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color

@Composable
internal actual fun rememberCalculatedAccountColor(
    accountColor: Color,
    fallbackColor: Color,
): Color = remember(accountColor, fallbackColor) {
    if (accountColor == Color.Unspecified) fallbackColor else accountColor
}
