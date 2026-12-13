package net.thunderbird.feature.navigation.drawer.dropdown.ui.folder

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import net.thunderbird.feature.mail.folder.FolderType
import net.thunderbird.feature.navigation.drawer.dropdown.resources.Res
import net.thunderbird.feature.navigation.drawer.dropdown.resources.navigation_drawer_dropdown_unified_drafts_title
import net.thunderbird.feature.navigation.drawer.dropdown.resources.navigation_drawer_dropdown_unified_inbox_title
import net.thunderbird.feature.navigation.drawer.dropdown.resources.navigation_drawer_dropdown_unified_outbox_title
import net.thunderbird.feature.navigation.drawer.dropdown.resources.navigation_drawer_dropdown_unified_sent_title
import net.thunderbird.feature.navigation.drawer.dropdown.resources.navigation_drawer_dropdown_unified_trash_title
import org.jetbrains.compose.resources.stringResource

/**
 * Mirrors the legacy Android formatter: special mailboxes get a localized name, every other folder shows
 * its own name.
 */
@Composable
internal actual fun rememberDrawerFolderNameFormatter(): DrawerFolderNameFormatter {
    val inbox = stringResource(Res.string.navigation_drawer_dropdown_unified_inbox_title)
    val outbox = stringResource(Res.string.navigation_drawer_dropdown_unified_outbox_title)
    val drafts = stringResource(Res.string.navigation_drawer_dropdown_unified_drafts_title)
    val sent = stringResource(Res.string.navigation_drawer_dropdown_unified_sent_title)
    val trash = stringResource(Res.string.navigation_drawer_dropdown_unified_trash_title)

    return remember(inbox, outbox, drafts, sent, trash) {
        DrawerFolderNameFormatter { folder ->
            if (folder.isLocalOnly) {
                when (folder.type) {
                    FolderType.OUTBOX -> outbox
                    FolderType.DRAFTS -> drafts
                    FolderType.SENT -> sent
                    FolderType.TRASH -> trash
                    else -> folder.name
                }
            } else {
                when (folder.type) {
                    FolderType.INBOX -> inbox
                    else -> folder.name
                }
            }
        }
    }
}
