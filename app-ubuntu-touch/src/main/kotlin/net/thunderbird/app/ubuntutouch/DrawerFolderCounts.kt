package net.thunderbird.app.ubuntutouch

import app.k9mail.legacy.mailstore.RemoteFolderTypeMapper
import app.k9mail.legacy.mailstore.displayFolderOrder
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderType
import com.fsck.k9.mail.FolderType as RemoteFolderType

/** A cached folder and how many of its cached messages are unread. */
internal data class DrawerFolderCount(val folder: MailFolder, val unread: Int)

/** Reads every account's cached folders and unread counts for the drawer, opened or not. */
internal fun interface DrawerFolderCounts {
    fun folders(account: AccountId): List<DrawerFolderCount>
}

/** Folder names and unread counts from Thunderbird's own store, which keeps them per folder. */
internal class StoreDrawerFolderCounts(private val stores: UtMessageStoreProvider) : DrawerFolderCounts {
    override fun folders(account: AccountId): List<DrawerFolderCount> {
        val store = stores.get(account)
        return stores.foldersInDisplayOrder(account).map { (id, folder) ->
            DrawerFolderCount(folder, store.getUnreadMessageCount(id))
        }
    }
}

/** The account's stored folders with their store ids, in Thunderbird's display order: Inbox, specials, the rest. */
internal fun UtMessageStoreProvider.foldersInDisplayOrder(account: AccountId): List<Pair<Long, MailFolder>> {
    val fromStore = get(account).getFolders(excludeLocalOnly = true) {
        DisplayOrderFolder(it.id, it.serverIdOrThrow(), it.name, it.type.toDisplayType(), it.isInTopGroup)
    }
    val order = displayFolderOrder<DisplayOrderFolder>({ it.type }, { it.topGroup }, { it.name })
    return fromStore.sortedWith(order).map { it.id to MailFolder(it.serverId, it.name) }
}

private class DisplayOrderFolder(
    val id: Long,
    val serverId: String,
    val name: String,
    val type: FolderType,
    val topGroup: Boolean,
)

internal fun RemoteFolderType.toDisplayType(): FolderType = with(RemoteFolderTypeMapper) { toFolderType() }
