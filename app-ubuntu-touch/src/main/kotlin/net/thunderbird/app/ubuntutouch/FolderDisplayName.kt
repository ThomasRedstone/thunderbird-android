package net.thunderbird.app.ubuntutouch

import kotlinx.coroutines.runBlocking
import net.thunderbird.feature.navigation.drawer.dropdown.resources.Res
import net.thunderbird.feature.navigation.drawer.dropdown.resources.navigation_drawer_dropdown_unified_inbox_title
import org.jetbrains.compose.resources.getString

/**
 * A folder's name as Thunderbird shows it, following the legacy `FolderNameFormatter` for a remote folder: the
 * server's INBOX (which Thunderbird always types as the Inbox) gets the localized "Inbox", every other folder its own
 * name. The label is the one the shared drawer's formatter uses, so the title, pickers and search agree with it.
 */
internal fun folderDisplayName(serverId: String, name: String, inbox: String = inboxDisplayName): String =
    if (serverId.equals(INBOX_SERVER_ID, ignoreCase = true)) inbox else name

/** [folderDisplayName] for a cached folder. */
internal val MailFolder.displayName: String
    get() = folderDisplayName(id, name)

private const val INBOX_SERVER_ID = "INBOX"

private val inboxDisplayName: String by lazy {
    runBlocking { getString(Res.string.navigation_drawer_dropdown_unified_inbox_title) }
}
