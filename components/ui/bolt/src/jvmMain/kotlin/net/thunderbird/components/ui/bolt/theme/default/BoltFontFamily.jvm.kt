package net.thunderbird.components.ui.bolt.theme.default

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font

internal const val BOLT_FONT_DIR = "net/thunderbird/components/ui/bolt/font"

/** Roboto's static weights, as classpath resources; see font/README.md beside them for their source and licence. */
internal val boltFontFiles = mapOf(
    FontWeight.Normal to "$BOLT_FONT_DIR/Roboto-Regular.ttf",
    FontWeight.Medium to "$BOLT_FONT_DIR/Roboto-Medium.ttf",
    FontWeight.Bold to "$BOLT_FONT_DIR/Roboto-Bold.ttf",
)

internal actual val boltFontFamily: FontFamily =
    FontFamily(boltFontFiles.map { (weight, resource) -> Font(resource, weight) })
