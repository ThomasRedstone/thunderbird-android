package net.thunderbird.feature.navigation.drawer.dropdown.ui.folder

import androidx.compose.runtime.Composable
import net.thunderbird.feature.mail.folder.api.Folder

/**
 * Formats the display name of a mail folder.
 *
 * Android delegates to the legacy `FolderNameFormatter` (Android `Resources`); desktop formats the name from
 * the folder's own name and type.
 */
internal fun interface DrawerFolderNameFormatter {
    fun displayName(folder: Folder): String
}

@Composable
internal expect fun rememberDrawerFolderNameFormatter(): DrawerFolderNameFormatter
