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
 * Serves only the previous (UT session) sync path, used when there is no UtSharedSync. On the shared engine, writes
 * go through Thunderbird's MessagingController and its pending commands, and LegacyWriteMigration hands whatever
 * is still journaled here to it once. Removed with that path.
 *
 * Idempotent flag assignments survive offline use; each replacement has a new acknowledgement identity.
 * Rows are keyed by folder and message server id; presence, flags and the mailbox generation come from the store.
 */
@Suppress("MagicNumber") // Fixed SQL projection indices.
internal class PendingFlagStore(
    private val database: MailDatabase,
    private val stores: UtMessageStoreProvider,
) {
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
        }
        database.execute("DELETE FROM pending_flags WHERE account=? AND id=?", account.toString(), action.id)
    }

    /** The queued change still describes the stored message: it is present and the mailbox generation is unchanged. */
    fun isCurrent(account: AccountId, action: PendingFlag): Boolean =
        reads.isPresent(account, action.folder, action.uid) &&
            reads.uidValidity(account, action.folder) == action.uidValidity

    fun discardFolder(account: AccountId, folder: String) =
        database.execute("DELETE FROM pending_flags WHERE account=? AND folder=?", account.toString(), folder)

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
