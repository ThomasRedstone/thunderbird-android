package net.thunderbird.components.ui.bolt.organism

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.DialogProperties

/**
 * The window properties a dialog is shown with on this platform.
 *
 * Android sizes a dialog window itself when [DialogProperties.usePlatformDefaultWidth] is set. Other platforms may need
 * to turn that off and size the dialog with [platformDialogWidth] instead.
 */
internal expect fun platformDialogProperties(properties: DialogProperties): DialogProperties

/**
 * The width a dialog's content takes when [properties] ask for the platform default width, applied to the content
 * of a dialog shown with [platformDialogProperties].
 */
internal expect fun Modifier.platformDialogWidth(properties: DialogProperties): Modifier

/**
 * The container colour of a [BasicDialog].
 */
@Composable
internal expect fun basicDialogContainerColor(): Color
