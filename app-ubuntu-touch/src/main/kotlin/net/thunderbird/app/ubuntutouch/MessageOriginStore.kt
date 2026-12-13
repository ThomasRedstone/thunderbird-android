package net.thunderbird.app.ubuntutouch

import net.thunderbird.feature.account.AccountId

/**
 * Which account connection a stored message was synchronised through, keyed by folder and message server id.
 * Thunderbird's store has no such field; without it a message cannot be shown to belong to the current connection.
 */
internal class MessageOriginStore(private val database: MailDatabase) {
    fun record(account: AccountId, folder: String, uid: String, binding: String) = database.execute(
        """INSERT INTO message_origins(account,folder,uid,binding) VALUES(?,?,?,?)
            ON CONFLICT(account,folder,uid) DO UPDATE SET binding=excluded.binding""",
        account.toString(),
        folder,
        uid,
        binding,
    )

    fun binding(account: AccountId, folder: String, uid: String): String? = database.query(
        "SELECT binding FROM message_origins WHERE account=? AND folder=? AND uid=?",
        account.toString(),
        folder,
        uid,
    ) { getText(0) }.singleOrNull()

    fun forget(account: AccountId, folder: String, uids: Collection<String>) = database.transaction {
        uids.forEach {
            database.execute(
                "DELETE FROM message_origins WHERE account=? AND folder=? AND uid=?",
                account.toString(),
                folder,
                it,
            )
        }
    }

    fun forgetAll(account: AccountId, folder: String) = database.execute(
        "DELETE FROM message_origins WHERE account=? AND folder=?",
        account.toString(),
        folder,
    )

    /** State tied to folders the server no longer has: message origins and queued flag changes. */
    fun forgetFolders(account: AccountId, folders: Collection<String>) = database.transaction {
        folders.forEach {
            database.execute("DELETE FROM message_origins WHERE account=? AND folder=?", account.toString(), it)
            database.execute("DELETE FROM pending_flags WHERE account=? AND folder=?", account.toString(), it)
        }
    }
}
