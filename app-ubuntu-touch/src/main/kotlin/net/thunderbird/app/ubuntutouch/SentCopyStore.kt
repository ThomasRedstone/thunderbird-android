package net.thunderbird.app.ubuntutouch

import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderType
import net.thunderbird.feature.mail.folder.api.SpecialFolderSelectionStrategy

/** The account's Sent folder choice. Thunderbird's controller files the Sent copy itself. */
internal class SentCopyStore(private val database: MailDatabase, private val stores: UtMessageStoreProvider) {
    private val selection = SpecialFolderSelectionStrategy()

    fun folders(account: AccountId): List<MailFolder> =
        StoreMailReads(stores).folders(account).sortedBy { it.name }

    fun target(account: AccountId): String? {
        val configured = database.query("SELECT folder FROM sent_settings WHERE account=?", account.toString()) {
            if (isNull(0)) null else getText(0)
        }
        if (configured.isNotEmpty()) return configured.single()
        return automatic(account)
    }

    /** Thunderbird's own automatic choice: the first folder the store knows as Sent. */
    fun automatic(account: AccountId): String? =
        selection.selectSpecialFolder(StoreMailReads(stores).remoteFolders(account), FolderType.SENT)?.serverId

    /** The user's choice: a folder, [NO_FOLDER] for no Sent copy, or null while Thunderbird's selection applies. */
    fun choice(account: AccountId): String? =
        database.query("SELECT folder FROM sent_settings WHERE account=?", account.toString()) {
            if (isNull(0)) NO_FOLDER else getText(0)
        }.singleOrNull()

    /** Forgets the user's choice, so the automatic selection applies again. */
    fun useAutomatic(account: AccountId) {
        database.execute("DELETE FROM sent_settings WHERE account=?", account.toString())
    }

    /** Records the Sent folder chosen in the setup wizard before the first sync; [NO_FOLDER] keeps the copy off. */
    fun seed(account: AccountId, folder: String) {
        database.execute(
            "INSERT OR REPLACE INTO sent_settings(account,folder) VALUES(?,?)",
            account.toString(),
            folder.takeUnless { it == NO_FOLDER },
        )
    }

    /** A null [folder] keeps the Sent copy off; see [useAutomatic] to follow the automatic selection instead. */
    fun configure(account: AccountId, folder: String?) {
        require(folder == null || folders(account).any { it.id == folder }) { "Choose a cached folder" }
        database.execute("INSERT OR REPLACE INTO sent_settings(account,folder) VALUES(?,?)", account.toString(), folder)
    }
}
