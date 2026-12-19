package net.thunderbird.app.ubuntutouch

import java.util.concurrent.ConcurrentHashMap
import net.thunderbird.feature.account.AccountId

private const val MIGRATED_KEY = "utWritePathMigrated"

/**
 * One-shot hand-over of the UT session's unsent changes to Thunderbird's controller when an account first runs on the
 * shared engine: queued flag changes ([PendingFlagStore]) and queued, never-submitted moves ([MailMoveStore]).
 *
 * Each entry is queued with the controller, which persists it as a pending command, and only then removed from its
 * journal. A crash between the two replays the entry on the next start, which is harmless: a flag is a set, and a move
 * whose message already left its folder finds nothing to move and is dropped. Nothing is left to apply twice.
 * Entries that no longer describe the mailbox (its UIDVALIDITY changed), moves already submitted (WORKING, UNKNOWN)
 * and copies stay in their journals for the user to review; the old path never replayed those either.
 * A marker in the account's own store records that the hand-over is done, so changes queued in the Move screen later
 * are not sent on their own.
 */
internal class LegacyWriteMigration(
    private val database: MailDatabase,
    private val stores: UtMessageStoreProvider,
    private val shared: UtSharedSync,
) {
    private val done = ConcurrentHashMap.newKeySet<AccountId>()

    fun migrate(account: AccountId) {
        if (account in done) return
        synchronized(this) {
            if (account in done) return
            val store = stores.get(account)
            if (store.getExtraString(MIGRATED_KEY) == null) {
                moveFlags(account)
                moveMoves(account)
                store.setExtraString(MIGRATED_KEY, "1")
            }
            done += account
        }
    }

    private fun moveFlags(account: AccountId) {
        val flags = PendingFlagStore(database, stores)
        val queued = flags.list(account)
        for (action in queued) {
            if (!flags.isCurrent(account, action)) continue
            shared.setFlags(account, action.folder, listOf(action.uid), action.flag, action.enabled)
            flags.acknowledge(account, action)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun moveMoves(account: AccountId) {
        val journal = MailMoveStore(database, stores)
        val reads = StoreMailReads(stores)
        val handOver = journal.list(account).filter {
            it.state == MailMoveState.QUEUED && it.kind == MailMoveKind.MOVE &&
                reads.uidValidity(account, it.source) == it.sourceValidity
        }
        for (move in handOver) {
            try {
                shared.refile(account, move.source, listOf(move.uid), RefileKind.MOVE, move.target)
            } catch (_: IllegalStateException) {
                // The message has left its folder already (an earlier hand-over, or the server): nothing to move.
            }
            journal.cancelQueued(move)
        }
    }
}
