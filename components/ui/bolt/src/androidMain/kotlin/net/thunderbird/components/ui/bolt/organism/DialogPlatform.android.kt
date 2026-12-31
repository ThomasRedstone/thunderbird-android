package net.thunderbird.components.ui.bolt.organism

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.DialogProperties
import net.thunderbird.components.ui.bolt.theme.BoltTheme

// The platform dialog window already gives a dialog the device's default width.
internal actual fun platformDialogProperties(properties: DialogProperties): DialogProperties = properties

internal actual fun Modifier.platformDialogWidth(properties: DialogProperties): Modifier = this

@Composable
internal actual fun basicDialogContainerColor(): Color = BoltTheme.colors.surface
