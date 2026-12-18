package net.thunderbird.app.ubuntutouch.settings

import net.thunderbird.app.ubuntutouch.MailFolderRole
import net.thunderbird.app.ubuntutouch.MailFolderRoleStore
import net.thunderbird.app.ubuntutouch.NO_FOLDER
import net.thunderbird.app.ubuntutouch.SentCopyStore
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.app.ubuntutouch.UtMessageStoreProvider
import net.thunderbird.app.ubuntutouch.folderType
import net.thunderbird.app.ubuntutouch.foldersInDisplayOrder
import net.thunderbird.app.ubuntutouch.toDisplayType
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.settings.impl.ui.folders.FolderDisplayFlags
import net.thunderbird.feature.account.settings.impl.ui.folders.FolderRoleState
import net.thunderbird.feature.account.settings.impl.ui.folders.RoleFolder
import net.thunderbird.feature.mail.folder.FolderType
import net.thunderbird.feature.mail.folder.api.Folder
import net.thunderbird.feature.mail.folder.api.FolderDetails

/**
 * Storage for the shared folder settings: which folder each special role points at, and each folder's display and
 * sync flags.
 *
 * Archive, Trash, Drafts and Spam are kept by [MailFolderRoleStore] and Sent by [SentCopyStore], the stores the move
 * and sent-copy code already reads, so a role chosen here is the one those features use. Without a choice they keep
 * Thunderbird's automatic selection. The flags live in Thunderbird's own message store, as on Android.
 *
 * Blocking; IO callers only.
 */
internal class UtFolderSettings(
    private val accounts: UtAccountManager,
    private val roles: MailFolderRoleStore,
    private val sent: SentCopyStore,
    private val stores: UtMessageStoreProvider,
) {
    /** Every folder the account has, in Thunderbird's display order. */
    fun folders(account: AccountId): List<RoleFolder> =
        stores.foldersInDisplayOrder(account).map { (_, folder) -> RoleFolder(folder.id, folder.name) }

    fun roleStates(account: AccountId): Map<FolderType, FolderRoleState> {
        val owner = accounts.findById(account) ?: return emptyMap()
        val explicit = roles.explicit(owner)
        val states = MailFolderRole.entries.associate { role ->
            role.folderType to FolderRoleState(explicit[role], roles.automatic(owner, role))
        }
        return states + (FolderType.SENT to FolderRoleState(sent.choice(account), sent.automatic(account)))
    }

    /** A null [folder] follows the automatic selection; [NO_FOLDER] leaves the role without a folder. */
    fun setRole(account: AccountId, type: FolderType, folder: String?) {
        val owner = checkNotNull(accounts.findById(account)) { "Unknown account" }
        if (type == FolderType.SENT) {
            when (folder) {
                null -> sent.useAutomatic(account)
                NO_FOLDER -> sent.configure(account, null)
                else -> sent.configure(account, folder)
            }
            return
        }
        val role = checkNotNull(MailFolderRole.entries.firstOrNull { it.folderType == type }) { "$type has no role" }
        accounts.withCurrentAccount(owner) { roles.configure(owner, role, folder) }
    }

    /** The flags of every folder, by server id. */
    fun flags(account: AccountId): Map<String, FolderDisplayFlags> =
        stores.get(account).getFolders(excludeLocalOnly = true) {
            it.serverIdOrThrow() to FolderDisplayFlags(it.isInTopGroup, it.isVisible, it.isSyncEnabled)
        }.toMap()

    fun setFlags(account: AccountId, folder: String, flags: FolderDisplayFlags) {
        val store = stores.get(account)
        val current = store.getFolder(folder) {
            FolderRow(
                Folder(it.id, it.name, it.type.toDisplayType(), it.isLocalOnly),
                it.isNotificationsEnabled,
                it.isPushEnabled,
            )
        } ?: error("Folder absent from cache")
        store.updateFolderSettings(
            FolderDetails(
                folder = current.folder,
                isInTopGroup = flags.isInTopGroup,
                isSyncEnabled = flags.isSyncEnabled,
                isVisible = flags.isVisible,
                isNotificationsEnabled = current.isNotificationsEnabled,
                isPushEnabled = current.isPushEnabled,
            ),
        )
    }
}

private class FolderRow(val folder: Folder, val isNotificationsEnabled: Boolean, val isPushEnabled: Boolean)
