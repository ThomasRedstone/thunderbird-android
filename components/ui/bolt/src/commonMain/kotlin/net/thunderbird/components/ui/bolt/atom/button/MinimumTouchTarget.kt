package net.thunderbird.components.ui.bolt.atom.button

import androidx.compose.ui.Modifier

/**
 * Makes a borderless button's hit area at least 48 dp square on platforms where Compose does not do it for us.
 *
 * Material reserves 48 dp of layout around a 40 dp button and relies on Compose extending a touch to the nearest small
 * target inside that space. Compose only does that for touch pointers.
 */
internal expect fun Modifier.minimumTouchTarget(): Modifier
