package net.thunderbird.app.ubuntutouch

import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId

internal data class PendingFlag(
    val id: Long,
    val folder: String,
    val uid: String,
    val flag: Flag,
    val enabled: Boolean,
    val uidValidity: Long,
)

/**
 * Idempotent flag assignments survive offline use; each replacement has a new acknowledgement identity.
 * Rows are keyed by folder and message server id; presence, flags and the mailbox generation come from the store.
 */
@Suppress("MagicNumber") // Fixed SQL projection indices.
internal class PendingFlagStore(
    private val database: MailDatabase,
    private val optionalStores: UtMessageStoreProvider?,
) {
    /** Listing and overlaying queued changes needs only the database; queueing and applying need the mail store. */
    private val stores: UtMessageStoreProvider
        get() = checkNotNull(optionalStores) { "Pending changes need the mail store" }
    private val reads get() = StoreMailReads(stores)

    fun enqueue(account: AccountId, folder: String, uid: String, flag: Flag, enabled: Boolean) =
        enqueueAll(listOf(MailMessageKey(account, folder, uid)), flag, enabled)

    fun enqueueAll(keys: List<MailMessageKey>, flag: Flag, enabled: Boolean) = database.transaction {
        require(keys.isNotEmpty() && keys.size <= MAX_MAIL_SELECTION && keys.distinct().size == keys.size)
        keys.forEach { enqueueOne(it, flag, enabled) }
    }

    private fun enqueueOne(key: MailMessageKey, flag: Flag, enabled: Boolean) {
        val (account, folder, uid) = key
        require(flag in setOf(Flag.SEEN, Flag.FLAGGED))
        check(
            MailMoveStore(database, stores).list(account).none {
                it.source == folder && it.uid == uid && it.state != MailMoveState.COMPLETE
            },
        ) { "Review pending move before changing flags" }
        check(reads.isPresent(account, folder, uid)) { "Message absent from cache" }
        val validity = checkNotNull(reads.uidValidity(account, folder)) { "Sync this folder before editing" }
        database.execute(
            """INSERT OR REPLACE INTO pending_flags(account,folder,uid,flag,enabled,uid_validity)
                VALUES(?,?,?,?,?,?)""",
            account.toString(),
            folder,
            uid,
            flag.name,
            if (enabled) 1 else 0,
            validity,
        )
    }

    fun list(account: AccountId): List<PendingFlag> = database.query(
        "SELECT id,folder,uid,flag,enabled,uid_validity FROM pending_flags WHERE account=? ORDER BY id",
        account.toString(),
    ) {
        PendingFlag(getLong(0), getText(1), getText(2), Flag.valueOf(getText(3)), getLong(4) != 0L, getLong(5))
    }

    /** The server accepted the change: it is applied to the stored message, then the queued row goes. */
    fun acknowledge(account: AccountId, action: PendingFlag) = database.transaction {
        if (list(account).none { it.id == action.id }) return@transaction
        if (reads.isPresent(account, action.folder, action.uid) &&
            reads.uidValidity(account, action.folder) == action.uidValidity
        ) {
            stores.backendStorage(account).getFolder(action.folder)
                .setMessageFlag(action.uid, action.flag, action.enabled)
            applyToOlderCache(account, action)
        }
        database.execute("DELETE FROM pending_flags WHERE account=? AND id=?", account.toString(), action.id)
    }

    /** The older cache still serves some readers; keep its flags in step with the store until they move. */
    private fun applyToOlderCache(account: AccountId, action: PendingFlag) {
        if (action.enabled) {
            database.execute(
                """INSERT OR IGNORE INTO flags(folder,uid,flag)
                    SELECT f.id,m.uid,? FROM folders f JOIN messages m ON m.folder=f.id
                    WHERE f.account=? AND f.server_id=? AND m.uid=?""",
                action.flag.name,
                account.toString(),
                action.folder,
                action.uid,
            )
        } else {
            database.execute(
                """DELETE FROM flags WHERE flag=? AND uid=?
                    AND folder IN (SELECT id FROM folders WHERE account=? AND server_id=?)""",
                action.flag.name,
                action.uid,
                account.toString(),
                action.folder,
            )
        }
    }

    fun discard(account: AccountId) =
        database.execute("DELETE FROM pending_flags WHERE account=?", account.toString())

    fun overlay(account: AccountId, folder: String, uid: String, flags: Set<Flag>): Set<Flag> {
        val queued = list(account).filter { it.folder == folder && it.uid == uid }
        if (queued.isEmpty()) return flags
        val validity = reads.uidValidity(account, folder)
        return flags.toMutableSet().apply {
            queued.filter { it.uidValidity == validity }.forEach {
                if (it.enabled) add(it.flag) else remove(it.flag)
            }
        }
    }
}
