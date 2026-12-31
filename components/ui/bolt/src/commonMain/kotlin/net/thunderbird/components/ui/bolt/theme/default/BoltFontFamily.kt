package net.thunderbird.components.ui.bolt.theme.default

import androidx.compose.ui.text.font.FontFamily

/**
 * The font family every style of [defaultTypography] uses: the platform's sans-serif on Android (Roboto), and the
 * bundled Roboto on the JVM, where the system sans-serif is whatever the desktop has (DejaVu Sans on Ubuntu Touch).
 */
internal expect val boltFontFamily: FontFamily
