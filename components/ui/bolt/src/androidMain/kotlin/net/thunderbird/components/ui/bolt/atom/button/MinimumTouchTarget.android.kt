package net.thunderbird.components.ui.bolt.atom.button

import androidx.compose.ui.Modifier

// Android delivers finger input as touch pointers, which Compose already extends to 48 dp.
internal actual fun Modifier.minimumTouchTarget(): Modifier = this
