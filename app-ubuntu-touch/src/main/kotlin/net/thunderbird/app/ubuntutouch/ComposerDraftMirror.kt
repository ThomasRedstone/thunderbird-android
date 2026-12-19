package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.Message
import net.thunderbird.feature.account.AccountId

/**
 * The composer's drafts in the account's Drafts folder, through Thunderbird's own saveDraft and deleteDraft.
 *
 * The `outgoing` row stays the edit buffer (attachments and the identity pick are keyed by it). This remembers which
 * Drafts message each row last became, so the next save replaces it and sending removes it.
 */
internal class ComposerDraftMirror(private val database: MailDatabase, private val shared: UtSharedSync) {
    init {
        database.execute(
            "CREATE TABLE IF NOT EXISTS draft_mirror(" +
                "account TEXT NOT NULL, outgoing TEXT NOT NULL, message_id INTEGER NOT NULL, " +
                "PRIMARY KEY(account, outgoing))",
        )
    }

    /** Stores the draft as [build] makes it, replacing the copy saved last time. False when it was not stored. */
    fun save(account: AccountId, outgoing: String, build: () -> Message): Boolean {
        val existing = messageId(account, outgoing)
        val saved = shared.begin(account).use { it.saveDraft(build(), existing) } ?: return false
        database.execute(
            "INSERT OR REPLACE INTO draft_mirror(account,outgoing,message_id) VALUES(?,?,?)",
            account.toString(),
            outgoing,
            saved,
        )
        return true
    }

    /** The edit buffer already standing for the stored Drafts message [messageId], if one is. */
    fun outgoingFor(account: AccountId, messageId: Long): String? = database.query(
        "SELECT outgoing FROM draft_mirror WHERE account=? AND message_id=?",
        account.toString(),
        messageId,
    ) { getText(0) }.firstOrNull()

    /** Records that [outgoing] is the edit buffer of the stored Drafts message [messageId]: saving replaces it. */
    fun link(account: AccountId, outgoing: String, messageId: Long) {
        database.execute(
            "INSERT OR REPLACE INTO draft_mirror(account,outgoing,message_id) VALUES(?,?,?)",
            account.toString(),
            outgoing,
            messageId,
        )
    }

    /** Removes the Drafts copy of [outgoing], if one was saved. */
    fun discard(account: AccountId, outgoing: String) {
        val saved = messageId(account, outgoing) ?: return
        shared.begin(account).use { it.deleteDraft(saved) }
        database.execute("DELETE FROM draft_mirror WHERE account=? AND outgoing=?", account.toString(), outgoing)
    }

    private fun messageId(account: AccountId, outgoing: String): Long? = database.query(
        "SELECT message_id FROM draft_mirror WHERE account=? AND outgoing=?",
        account.toString(),
        outgoing,
    ) { getLong(0) }.firstOrNull()
}
