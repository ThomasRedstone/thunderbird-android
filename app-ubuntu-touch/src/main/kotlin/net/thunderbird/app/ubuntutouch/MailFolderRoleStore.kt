package net.thunderbird.app.ubuntutouch

import net.thunderbird.feature.mail.folder.FolderType
import net.thunderbird.feature.mail.folder.api.SpecialFolderSelectionStrategy

internal enum class MailFolderRole(val title: String) { ARCHIVE("Archive"), TRASH("Trash") }

/**
 * Where Archive and Trash go. A mapping the user chose is kept per connection: a connection change or a folder the
 * server removed invalidates it. Without one, the folder Thunderbird would select automatically for the role (the
 * first store folder of that type, as on Android) stands in.
 */
internal class MailFolderRoleStore(private val database: MailDatabase, private val stores: UtMessageStoreProvider) {
    private val reads = StoreMailReads(stores)
    private val selection = SpecialFolderSelectionStrategy()

    fun read(account: UtMailAccount): Map<MailFolderRole, String> {
        val explicit = database.query(
            "SELECT role,folder FROM folder_roles WHERE account=? AND binding=?",
            account.id.toString(),
            mailCacheBinding(account),
        ) { getText(0) to getText(1) }
            .mapNotNull { (role, folder) ->
                MailFolderRole.entries.firstOrNull { it.name == role }
                    ?.takeIf { reads.hasFolder(account.id, folder) }?.let { it to folder }
            }.toMap()
        val remote = reads.remoteFolders(account.id)
        return MailFolderRole.entries.mapNotNull { role ->
            explicit[role]?.let { role to it }
                ?: selection.selectSpecialFolder(remote, role.folderType())?.let { role to it.serverId }
        }.toMap()
    }

    /** A null [target] clears the user's choice; the automatic selection, if any, applies again. */
    fun configure(account: UtMailAccount, role: MailFolderRole, target: String?) = database.transaction {
        check(AccountSettingsStorage(database).all().singleOrNull { it.id == account.id } == account)
        if (target != null) check(reads.hasFolder(account.id, target)) { "Folder absent from cache" }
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

private fun MailFolderRole.folderType(): FolderType = when (this) {
    MailFolderRole.ARCHIVE -> FolderType.ARCHIVE
    MailFolderRole.TRASH -> FolderType.TRASH
}
