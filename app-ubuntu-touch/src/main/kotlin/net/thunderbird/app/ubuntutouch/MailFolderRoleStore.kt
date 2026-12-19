package net.thunderbird.app.ubuntutouch

import net.thunderbird.feature.account.settings.impl.ui.folders.SpecialFolderRolesSetting
import net.thunderbird.feature.mail.folder.FolderType
import net.thunderbird.feature.mail.folder.api.RemoteFolder
import net.thunderbird.feature.mail.folder.api.SpecialFolderSelectionStrategy

/** The stored choice for a role the user wants to have no folder. */
internal const val NO_FOLDER = SpecialFolderRolesSetting.NONE

/**
 * The special folder roles with a stored folder. Archive and Trash are move destinations; Drafts and Spam are only
 * stored, for the folder settings, until a feature uses them. Sent is stored by [SentCopyStore].
 */
internal enum class MailFolderRole(val title: String, val isMoveDestination: Boolean = true) {
    ARCHIVE("Archive"),
    TRASH("Trash"),
    DRAFTS("Drafts", isMoveDestination = false),
    SPAM("Spam", isMoveDestination = false),
}

/**
 * Where Archive and Trash go. A mapping the user chose is kept per connection: a connection change or a folder the
 * server removed invalidates it. Without one, the folder Thunderbird would select automatically for the role (the
 * first store folder of that type, as on Android) stands in.
 */
internal class MailFolderRoleStore(private val database: MailDatabase, private val stores: UtMessageStoreProvider) {
    private val reads = StoreMailReads(stores)
    private val selection = SpecialFolderSelectionStrategy()

    /**
     * The user's own choices that still hold: a folder the store has, or [NO_FOLDER] where the user chose to have
     * no folder for the role.
     */
    fun explicit(account: UtMailAccount): Map<MailFolderRole, String> = database.query(
        "SELECT role,folder FROM folder_roles WHERE account=? AND binding=?",
        account.id.toString(),
        mailCacheBinding(account),
    ) { getText(0) to getText(1) }
        .mapNotNull { (role, folder) ->
            MailFolderRole.entries.firstOrNull { it.name == role }
                ?.takeIf { folder == NO_FOLDER || reads.hasFolder(account.id, folder) }?.let { it to folder }
        }.toMap()

    fun read(account: UtMailAccount): Map<MailFolderRole, String> {
        val explicit = explicit(account)
        val remote = reads.remoteFolders(account.id)
        return MailFolderRole.entries.mapNotNull { role ->
            val chosen = explicit[role]
            val folder = if (chosen == null) automatic(remote, role) else chosen.takeUnless { it == NO_FOLDER }
            folder?.let { role to it }
        }.toMap()
    }

    /** The folder Thunderbird's automatic selection picks for [role], whatever the user chose. */
    fun automatic(account: UtMailAccount, role: MailFolderRole): String? =
        automatic(reads.remoteFolders(account.id), role)

    private fun automatic(remote: List<RemoteFolder>, role: MailFolderRole): String? =
        selection.selectSpecialFolder(remote, role.folderType)?.serverId

    /**
     * Records a role chosen in the account setup wizard before the first sync, when no folder is cached yet. The
     * choice is checked when read ([explicit]), so a folder the server turns out not to have is ignored.
     */
    fun seed(account: UtMailAccount, role: MailFolderRole, target: String) = database.transaction {
        database.execute("DELETE FROM folder_roles WHERE account=? AND role=?", account.id.toString(), role.name)
        database.execute(
            "INSERT INTO folder_roles(account,role,folder,binding) VALUES(?,?,?,?)",
            account.id.toString(),
            role.name,
            target,
            mailCacheBinding(account),
        )
    }

    /**
     * A null [target] clears the user's choice; the automatic selection, if any, applies again. [NO_FOLDER] keeps the
     * role without a folder, whatever the automatic selection would pick.
     */
    fun configure(account: UtMailAccount, role: MailFolderRole, target: String?) = database.transaction {
        check(AccountSettingsStorage(database).all().singleOrNull { it.id == account.id } == account)
        if (target != null && target != NO_FOLDER) {
            check(reads.hasFolder(account.id, target)) { "Folder absent from cache" }
        }
        database.execute("DELETE FROM folder_roles WHERE account=? AND role=?", account.id.toString(), role.name)
        if (target != null) {
            database.execute(
                "INSERT INTO folder_roles(account,role,folder,binding) VALUES(?,?,?,?)",
                account.id.toString(),
                role.name,
                target,
                mailCacheBinding(account),
            )
        }
    }
}

/** The folder type Thunderbird's automatic selection looks for to fill this role. */
internal val MailFolderRole.folderType: FolderType get() = when (this) {
    MailFolderRole.ARCHIVE -> FolderType.ARCHIVE
    MailFolderRole.TRASH -> FolderType.TRASH
    MailFolderRole.DRAFTS -> FolderType.DRAFTS
    MailFolderRole.SPAM -> FolderType.SPAM
}
