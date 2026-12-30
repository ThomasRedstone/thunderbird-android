package net.thunderbird.app.ubuntutouch

import app.k9mail.legacy.mailstore.RemoteFolderTypeMapper
import app.k9mail.legacy.mailstore.displayFolderOrder
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderId
import net.thunderbird.feature.mail.folder.FolderType
import net.thunderbird.feature.search.legacy.LocalMessageSearch
import com.fsck.k9.mail.FolderType as RemoteFolderType

/**
 * A cached folder, how many of its cached messages are unread and how many are starred (flagged), and whether the user
 * hid it from the drawer.
 */
internal data class DrawerFolderCount(
    val folder: MailFolder,
    val unread: Int,
    val hidden: Boolean = false,
    val starred: Int = 0,
)

/** Reads every account's cached folders and unread counts for the drawer, opened or not. */
internal fun interface DrawerFolderCounts {
    fun folders(account: AccountId): List<DrawerFolderCount>
}

/** Folder names, unread and starred counts from Thunderbird's own store, which keeps them per folder. */
internal class StoreDrawerFolderCounts(private val stores: UtMessageStoreProvider) : DrawerFolderCounts {
    override fun folders(account: AccountId): List<DrawerFolderCount> {
        val store = stores.get(account)
        val shown = stores.foldersInDisplayOrder(account, includeHidden = false).map { it.first }.toSet()
        return stores.foldersInDisplayOrder(account).map { (id, folder) ->
            DrawerFolderCount(
                folder,
                store.getUnreadMessageCount(id),
                hidden = id !in shown,
                starred = store.getStarredMessageCount(LocalMessageSearch().apply { addAllowedFolder(id) }.conditions),
            )
        }
    }
}

/**
 * The account's stored folders with their store ids, in Thunderbird's display order: Inbox, specials, the rest.
 * Folders the user hid in the folder settings are left out unless [includeHidden]; with [markHidden] the ones kept
 * carry [MailFolder.hidden].
 */
internal fun UtMessageStoreProvider.foldersInDisplayOrder(
    account: AccountId,
    includeHidden: Boolean = true,
    markHidden: Boolean = false,
): List<Pair<FolderId, MailFolder>> {
    val fromStore = get(account).getFolders(excludeLocalOnly = true) {
        DisplayOrderFolder(it.id, it.serverIdOrThrow(), it.name, it.type.toDisplayType(), it.isInTopGroup, it.isVisible)
    }.distinctBy { it.serverId } // a second row for a server id is never removed; the first is the synced one
        .filter { includeHidden || it.visible }
    val order = displayFolderOrder<DisplayOrderFolder>({ it.type }, { it.topGroup }, { it.name })
    return fromStore.sortedWith(order).map {
        it.id to
            MailFolder(it.serverId, it.name, hidden = markHidden && !it.visible)
    }
}

private class DisplayOrderFolder(
    val id: FolderId,
    val serverId: String,
    val name: String,
    val type: FolderType,
    val topGroup: Boolean,
    val visible: Boolean,
)

internal fun RemoteFolderType.toDisplayType(): FolderType = with(RemoteFolderTypeMapper) { toFolderType() }
