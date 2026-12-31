package net.thunderbird.components.ui.bolt.atom.button

import androidx.compose.foundation.layout.sizeIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val MinimumTouchTarget: Dp = 48.dp

// Compose Desktop turns every AWT event into a mouse pointer, so the 48 dp touch extension never applies. On Ubuntu
// Touch a finger arrives through Xwayland as exactly such an event, and a 40 dp button took taps on 40 dp only. Growing
// the button into the 48 dp Material already reserves for it keeps the layout and gives the finger the full target.
internal actual fun Modifier.minimumTouchTarget(): Modifier =
    sizeIn(minWidth = MinimumTouchTarget, minHeight = MinimumTouchTarget)
