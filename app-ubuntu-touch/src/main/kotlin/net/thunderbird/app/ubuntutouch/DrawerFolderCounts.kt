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

/** Counts unread messages from the cache tables; local flag changes are already applied there. */
internal class CachedDrawerFolderCounts(private val database: MailDatabase) : DrawerFolderCounts {
    override fun folders(account: AccountId): List<DrawerFolderCount> = database.query(
        """SELECT f.server_id, f.name, (
               SELECT COUNT(*) FROM messages m WHERE m.folder = f.id AND NOT EXISTS (
                   SELECT 1 FROM flags g WHERE g.folder = m.folder AND g.uid = m.uid AND g.flag IN ('SEEN','DELETED')))
           FROM folders f WHERE f.account = ? ORDER BY f.name""",
        account.toString(),
    ) { DrawerFolderCount(MailFolder(getText(0), getText(1)), getLong(2).toInt()) }
}

/**
 * Folder names and unread counts from Thunderbird's own store, which keeps them per folder.
 * An install that predates the store keeps showing [fallback] (its older cache) until the first sync fills the store.
 */
internal class StoreDrawerFolderCounts(
    private val stores: UtMessageStoreProvider,
    private val fallback: DrawerFolderCounts,
) : DrawerFolderCounts {
    override fun folders(account: AccountId): List<DrawerFolderCount> {
        val store = stores.get(account)
        val fromStore = store.getFolders(excludeLocalOnly = true) {
            DrawerFolder(it.id, it.serverIdOrThrow(), it.name, it.type.toDisplayType(), it.isInTopGroup)
        }
        if (fromStore.isEmpty()) return fallback.folders(account)
        val order = displayFolderOrder<DrawerFolder>({ it.type }, { it.topGroup }, { it.name })
        return fromStore.sortedWith(order).map {
            DrawerFolderCount(MailFolder(it.serverId, it.name), store.getUnreadMessageCount(it.id))
        }
    }

    private class DrawerFolder(
        val id: Long,
        val serverId: String,
        val name: String,
        val type: FolderType,
        val topGroup: Boolean,
    )

    private fun RemoteFolderType.toDisplayType(): FolderType = with(RemoteFolderTypeMapper) { toFolderType() }
}
