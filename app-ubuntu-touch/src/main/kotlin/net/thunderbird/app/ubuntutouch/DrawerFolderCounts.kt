package net.thunderbird.app.ubuntutouch

import net.thunderbird.feature.account.AccountId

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
