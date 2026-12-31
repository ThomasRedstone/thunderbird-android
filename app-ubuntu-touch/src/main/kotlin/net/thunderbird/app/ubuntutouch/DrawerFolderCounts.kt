package net.thunderbird.app.ubuntutouch

import app.k9mail.legacy.mailstore.RemoteFolderTypeMapper
import app.k9mail.legacy.mailstore.displayFolderOrder
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderId
import net.thunderbird.feature.mail.folder.FolderType
import com.fsck.k9.mail.FolderType as RemoteFolderType

/**
 * A cached folder, how many of its cached messages are unread and how many are starred (flagged), and whether the user
 * hid it from the drawer. [type] is the folder's role as Thunderbird's `FolderTypeMapper` gives it from the account's
 * special folders (the Outbox's own type for the Outbox, whose [unread] is its message count, as on Android), and
 * [topGroup] the folder's "top group" setting; with the name they give Thunderbird's drawer order.
 */
internal data class DrawerFolderCount(
    val folder: MailFolder,
    val unread: Int,
    val hidden: Boolean = false,
    val starred: Int = 0,
    val type: FolderType = FolderType.REGULAR,
    val topGroup: Boolean = false,
)

/** Reads every account's cached folders and unread counts for the drawer, opened or not. */
internal fun interface DrawerFolderCounts {
    fun folders(account: AccountId): List<DrawerFolderCount>

    /** The server's folder hierarchy delimiter, which the drawer splits folder names on to nest them. */
    fun pathDelimiter(account: AccountId): String = DEFAULT_FOLDER_PATH_DELIMITER
}

/** Thunderbird's `LegacyAccount.folderPathDelimiter` before the server has told it otherwise. */
internal const val DEFAULT_FOLDER_PATH_DELIMITER = "/"

/** The server id of each special folder an account has (Sent, Drafts, Trash, Archive, Spam), as its roles stand. */
internal fun interface DrawerSpecialFolders {
    fun of(account: AccountId): Map<FolderType, String>
}

/**
 * The drawer's folders from Thunderbird's own store, the way Android's `DefaultDisplayFolderRepository` reads them:
 * `getDisplayFolders` with the Outbox (created if the account has none yet, as Android's `getOutboxFolderId` does),
 * each folder typed from the account's [specialFolders], in `displayFolderOrder`.
 */
internal class StoreDrawerFolderCounts(
    private val stores: UtMessageStoreProvider,
    private val specialFolders: DrawerSpecialFolders = DrawerSpecialFolders { emptyMap() },
    private val delimiters: (AccountId) -> String? = { null },
    private val outbox: (AccountId) -> FolderId? = { null },
) : DrawerFolderCounts {
    override fun folders(account: AccountId): List<DrawerFolderCount> {
        val store = stores.get(account)
        val outboxId = outbox(account)
        val roles = specialFolders.of(account).entries.associate { (type, serverId) -> serverId to type }
        val folders = store.getDisplayFolders(includeHiddenFolders = true, outboxFolderId = outboxId) { folder ->
            val serverId = folder.serverId
            when {
                folder.id == outboxId -> DrawerFolderCount(
                    MailFolder(OUTBOX_DRAWER_FOLDER, folder.name),
                    folder.unreadMessageCount, // the message count, for the Outbox
                    // Android lists the Outbox whatever its visibility.
                    starred = folder.starredMessageCount,
                    type = FolderType.OUTBOX,
                    topGroup = folder.isInTopGroup,
                )

                serverId == null || folder.isLocalOnly -> null

                else -> DrawerFolderCount(
                    MailFolder(serverId, folder.name),
                    folder.unreadMessageCount,
                    hidden = !folder.isVisible,
                    starred = folder.starredMessageCount,
                    type = roles[serverId] ?: inboxOrRegular(serverId),
                    topGroup = folder.isInTopGroup,
                )
            }
        }.filterNotNull()
            .distinctBy { it.folder.id } // a second row for a server id is never removed; the first is the synced one
        return folders.sortedWith(drawerFolderOrder)
    }

    override fun pathDelimiter(account: AccountId): String =
        delimiters(account)?.takeIf { it.isNotEmpty() } ?: DEFAULT_FOLDER_PATH_DELIMITER
}

/** Thunderbird's display order for the drawer: Inbox, Outbox, the special folders, the top group, then by name. */
internal val drawerFolderOrder: Comparator<DrawerFolderCount> =
    displayFolderOrder({ it.type }, { it.topGroup }, { it.folder.name })

/** The Inbox's type for the server's INBOX, which Thunderbird always takes as the account's Inbox. */
internal fun inboxOrRegular(serverId: String): FolderType =
    if (serverId.equals(INBOX_SERVER_ID, ignoreCase = true)) FolderType.INBOX else FolderType.REGULAR

private const val INBOX_SERVER_ID = "INBOX"

/**
 * The drawer's id for the account's Outbox, which is a local folder with no server id. IMAP mailbox names cannot
 * hold a NUL, so no server folder can have it.
 */
internal const val OUTBOX_DRAWER_FOLDER = "\u0000outbox"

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
