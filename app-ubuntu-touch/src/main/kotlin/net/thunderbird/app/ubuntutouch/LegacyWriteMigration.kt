package net.thunderbird.app.ubuntutouch

import java.util.concurrent.ConcurrentHashMap
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId

private const val MIGRATED_KEY = "utWritePathMigrated"
private const val DRAFTS_MIGRATED_KEY = "utDraftsMirrored"

/**
 * One-shot hand-over of the previous UT session's unsent changes to Thunderbird's controller when an account first runs
 * on the shared engine: queued flag changes (`pending_flags`), queued, never-submitted moves (`mail_moves`), and the
 * composer's drafts that were never copied into the Drafts folder.
 *
 * It reads the old journals with plain SQL, so no class of the old path is needed to run it. Each flag or move is
 * queued with the controller, which persists it as a pending command, and only then removed from its journal. A crash
 * between the two replays the entry on the next start, which is harmless: a flag is a set, and a move whose message
 * already left its folder finds nothing to move and is dropped. Nothing is left to apply twice. An exception leaves
 * the entry in its journal and the account unmarked, so the next start tries again.
 * Entries that no longer describe the mailbox (its UIDVALIDITY changed), moves already submitted (WORKING, UNKNOWN)
 * and copies stay in their journals for the user to review; the old path never replayed those either.
 * A marker in the account's own store records that the hand-over is done, so changes queued in the Move screen later
 * are not sent on their own.
 *
 * Drafts are not removed from anywhere: the `outgoing` rows stay the composer's edit buffer. A draft counts as migrated
 * when its `draft_mirror` row links it to a stored Drafts message. See [migrateDrafts].
 */
internal class LegacyWriteMigration(
    private val database: MailDatabase,
    private val stores: UtMessageStoreProvider,
    private val shared: UtSharedSync,
    private val accounts: UtAccountManager? = null,
) {
    private val done = ConcurrentHashMap.newKeySet<AccountId>()
    private val draftsDone = ConcurrentHashMap.newKeySet<AccountId>()

    fun migrate(account: AccountId) {
        if (account !in done) {
            synchronized(this) {
                if (account !in done) {
                    val store = stores.get(account)
                    if (store.getExtraString(MIGRATED_KEY) == null) {
                        moveFlags(account)
                        moveMoves(account)
                        store.setExtraString(MIGRATED_KEY, "1")
                    }
                    done += account
                }
            }
        }
        migrateDrafts(account)
    }

    /**
     * Copies every composer draft that has no Drafts-folder copy into the account's Drafts folder, so a draft written
     * before drafts were mirrored is not only in `mail.sqlite`. Waits (without marking) until the account's Drafts
     * folder is known; a draft that cannot be stored is left as it is and tried again next start.
     * Returns how many drafts were copied by this call.
     */
    @Suppress("TooGenericExceptionCaught", "ReturnCount")
    fun migrateDrafts(account: AccountId): Int {
        val owner = accounts?.findById(account)
        if (owner == null || account in draftsDone) return 0
        synchronized(this) {
            if (account in draftsDone) return 0
            val store = stores.get(account)
            if (store.getExtraString(DRAFTS_MIGRATED_KEY) != null) {
                draftsDone += account
                return 0
            }
            val outgoing = OutgoingMailStore(database)
            val unlinked = outgoing.list(account).filter { it.state == OutgoingState.DRAFT }.map { it.id }.filter {
                database.query(
                    "SELECT 1 FROM draft_mirror WHERE account=? AND outgoing=?",
                    account.toString(),
                    it,
                ) { getLong(0) }.isEmpty()
            }
            if (unlinked.isNotEmpty() && !shared.hasDraftsFolder(account)) return 0
            val mirror = ComposerDraftMirror(database, shared)
            var copied = 0
            var complete = true
            for (draft in unlinked) {
                val saved = try {
                    mirror.save(account, draft) { outgoing.buildDraft(owner, draft, null) }
                } catch (_: Exception) {
                    false
                }
                if (saved) copied++ else complete = false
            }
            if (complete) {
                store.setExtraString(DRAFTS_MIGRATED_KEY, "1")
                draftsDone += account
            }
            return copied
        }
    }

    @Suppress("MagicNumber") // Fixed SQL projection indices.
    private fun moveFlags(account: AccountId) {
        val reads = StoreMailReads(stores)
        val queued = database.query(
            "SELECT id,folder,uid,flag,enabled,uid_validity FROM pending_flags WHERE account=? ORDER BY id",
            account.toString(),
        ) {
            LegacyFlag(getLong(0), getText(1), getText(2), Flag.valueOf(getText(3)), getLong(4) != 0L, getLong(5))
        }
        for (action in queued) {
            val current = reads.isPresent(account, action.folder, action.uid) &&
                reads.uidValidity(account, action.folder) == action.uidValidity
            if (!current) continue
            shared.setFlags(account, action.folder, listOf(action.uid), action.flag, action.enabled)
            database.execute("DELETE FROM pending_flags WHERE account=? AND id=?", account.toString(), action.id)
        }
    }

    @Suppress("TooGenericExceptionCaught", "MagicNumber")
    private fun moveMoves(account: AccountId) {
        val reads = StoreMailReads(stores)
        val queued = database.query(
            "SELECT id,source,uid,target,source_validity FROM mail_moves " +
                "WHERE account=? AND state='QUEUED' AND kind='MOVE' ORDER BY rowid",
            account.toString(),
        ) {
            LegacyMove(getText(0), getText(1), getText(2), getText(3), getLong(4))
        }
        for (move in queued.filter { reads.uidValidity(account, it.source) == it.sourceValidity }) {
            try {
                shared.refile(account, move.source, listOf(move.uid), RefileKind.MOVE, move.target)
            } catch (_: IllegalStateException) {
                // The message has left its folder already (an earlier hand-over, or the server): nothing to move.
            }
            database.execute(
                "DELETE FROM mail_moves WHERE account=? AND id=? AND state='QUEUED'",
                account.toString(),
                move.id,
            )
        }
    }

    private class LegacyFlag(
        val id: Long,
        val folder: String,
        val uid: String,
        val flag: Flag,
        val enabled: Boolean,
        val uidValidity: Long,
    )

    private class LegacyMove(
        val id: String,
        val source: String,
        val uid: String,
        val target: String,
        val sourceValidity: Long,
    )
}
