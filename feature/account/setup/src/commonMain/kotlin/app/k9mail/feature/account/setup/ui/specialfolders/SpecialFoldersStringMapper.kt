package app.k9mail.feature.account.setup.ui.specialfolders

import androidx.compose.runtime.Composable
import app.k9mail.feature.account.common.domain.entity.SpecialFolderOption
import app.k9mail.feature.account.setup.resources.Res
import app.k9mail.feature.account.setup.resources.account_setup_special_folders_folder_automatic
import app.k9mail.feature.account.setup.resources.account_setup_special_folders_folder_none
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SpecialFolderOption.toResourceString(): String = when (this) {
    is SpecialFolderOption.None -> {
        val noneString = stringResource(Res.string.account_setup_special_folders_folder_none)
        if (isAutomatic) {
            stringResource(Res.string.account_setup_special_folders_folder_automatic, noneString)
        } else {
            noneString
        }
    }

    is SpecialFolderOption.Regular -> remoteFolder.displayName

    is SpecialFolderOption.Special -> {
        if (isAutomatic) {
            stringResource(Res.string.account_setup_special_folders_folder_automatic, remoteFolder.displayName)
        } else {
            remoteFolder.displayName
        }
    }
}
