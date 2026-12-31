package net.thunderbird.components.ui.bolt.organism

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import net.thunderbird.components.ui.bolt.theme.BoltTheme

// Compose Desktop's platform default width is a desktop step: 320 dp for any window under 480 dp, 440 dp under 600 dp.
// On a phone-sized window that is far narrower than the dialog Android shows on the same screen, so a title such as
// "Confirm mark all as read" wraps. Turn it off and size the dialog the way the Android dialog window does.
internal actual fun platformDialogProperties(properties: DialogProperties): DialogProperties =
    if (properties.usePlatformDefaultWidth) {
        DialogProperties(
            dismissOnBackPress = properties.dismissOnBackPress,
            dismissOnClickOutside = properties.dismissOnClickOutside,
            usePlatformDefaultWidth = false,
            usePlatformInsets = properties.usePlatformInsets,
            useSoftwareKeyboardInset = properties.useSoftwareKeyboardInset,
            scrimColor = properties.scrimColor,
        )
    } else {
        properties
    }

internal actual fun Modifier.platformDialogWidth(properties: DialogProperties): Modifier =
    if (properties.usePlatformDefaultWidth) {
        layout { measurable, constraints ->
            if (!constraints.hasBoundedWidth || !constraints.hasBoundedHeight) {
                val placeable = measurable.measure(constraints)
                return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }
            val width = androidDialogWidth(
                windowWidth = constraints.maxWidth.toDp(),
                windowHeight = constraints.maxHeight.toDp(),
            ).roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
            val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
    } else {
        this
    }

/**
 * The content width of an Android dialog window on a screen of this size: the platform's minimum dialog width (95% of
 * the width in portrait, 65% in landscape) less the 24 dp inset the dialog background draws on each side, kept within
 * Material 3's 280 to 560 dp. On a 432 dp wide phone that is 362.4 dp.
 */
internal fun androidDialogWidth(windowWidth: Dp, windowHeight: Dp): Dp {
    val fraction = if (windowWidth < windowHeight) PORTRAIT_MIN_WIDTH else LANDSCAPE_MIN_WIDTH
    return (windowWidth * fraction - DialogBackgroundInset * 2).coerceIn(MinDialogWidth, MaxDialogWidth)
}

// A BasicDialog stands in for the Material alert dialogs Thunderbird for Android shows, whose container is
// surfaceContainerHigh as Material 3 specifies for dialogs.
@Composable
internal actual fun basicDialogContainerColor(): Color = BoltTheme.colors.surfaceContainerHigh

private const val PORTRAIT_MIN_WIDTH = 0.95f
private const val LANDSCAPE_MIN_WIDTH = 0.65f
private val DialogBackgroundInset = 24.dp
private val MinDialogWidth = 280.dp
private val MaxDialogWidth = 560.dp
