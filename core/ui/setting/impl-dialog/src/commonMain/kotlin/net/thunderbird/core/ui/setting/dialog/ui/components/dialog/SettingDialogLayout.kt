package net.thunderbird.core.ui.setting.dialog.ui.components.dialog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import net.thunderbird.components.ui.bolt.organism.AlertDialog
import net.thunderbird.components.ui.bolt.theme.BoltTheme
import net.thunderbird.core.ui.setting.dialog.resources.Res
import net.thunderbird.core.ui.setting.dialog.resources.core_ui_setting_dialog_button_accept
import net.thunderbird.core.ui.setting.dialog.resources.core_ui_setting_dialog_button_cancel
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SettingDialogLayout(
    title: String,
    icon: ImageVector?,
    onConfirmClick: () -> Unit,
    onDismissClick: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    confirmButtonEnabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    AlertDialog(
        title = title,
        icon = icon,
        confirmText = stringResource(Res.string.core_ui_setting_dialog_button_accept),
        onConfirmClick = onConfirmClick,
        dismissText = stringResource(Res.string.core_ui_setting_dialog_button_cancel),
        onDismissClick = onDismissClick,
        onDismissRequest = onDismissRequest,
        confirmButtonEnabled = confirmButtonEnabled,
        modifier = modifier,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(BoltTheme.spacings.half),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(state = rememberScrollState()),
        ) {
            content()
        }
    }
}
