package net.thunderbird.feature.navigation.drawer.dropdown.ui.folder

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import app.k9mail.legacy.ui.folder.FolderNameFormatter

@Composable
internal actual fun rememberDrawerFolderNameFormatter(): DrawerFolderNameFormatter {
    val resources = LocalResources.current
    return remember {
        val formatter = FolderNameFormatter(resources)
        DrawerFolderNameFormatter { folder -> formatter.displayName(folder) }
    }
}
