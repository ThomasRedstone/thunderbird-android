package net.thunderbird.app.ubuntutouch

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderRole

/**
 * Which account's Inbox is being checked now and when each was last checked successfully. The automatic timer, the
 * start-up sync and a manual refresh all pass through here, so the timer never repeats a check already in flight.
 */
internal class UtInboxChecks(private val now: () -> Long = System::currentTimeMillis) {
    private val running = ConcurrentHashMap<AccountId, CompletableDeferred<Boolean>>()
    private val successes = ConcurrentHashMap<AccountId, Long>()
    private val finished = MutableSharedFlow<AccountId>(extraBufferCapacity = BUFFER)

    /** An account whose automatic check has just ended, so its cached mail may have changed. */
    val automaticallyChecked: SharedFlow<AccountId> = finished.asSharedFlow()

    /** The time of the last successful check, or 0 when there has been none since the app started. */
    fun lastSuccess(id: AccountId): Long = successes[id] ?: 0L

    /**
     * The timer's check. When a check of [id] is already running, waits for it and takes its outcome instead of
     * running [check]; a failure is thrown so that the timer backs off.
     */
    suspend fun automatic(id: AccountId, check: suspend () -> Unit) {
        val mine = CompletableDeferred<Boolean>()
        val other = running.putIfAbsent(id, mine)
        if (other != null) {
            check(other.await()) { "The mail check already running failed" }
            return
        }
        var succeeded = false
        try {
            check()
            succeeded = true
        } finally {
            finish(id, mine, succeeded)
            finished.tryEmit(id)
        }
    }

    /** A manual refresh: it always runs, because the user asked for the server's state as of now. */
    fun manual(id: AccountId, check: () -> Unit) {
        val mine = CompletableDeferred<Boolean>()
        // When another check holds the place, this one only records its success.
        running.putIfAbsent(id, mine)
        var succeeded = false
        try {
            check()
            succeeded = true
        } finally {
            finish(id, mine, succeeded)
        }
    }

    /**
     * The start-up sync: it races the first automatic check, so it waits for one already running and only runs
     * [check] if that one failed. Blocking; [ensureActive] lets the user cancel the wait.
     */
    fun startUp(id: AccountId, ensureActive: () -> Unit, check: () -> Unit) {
        val other = running[id]
        if (other != null) {
            while (!other.isCompleted) {
                ensureActive()
                Thread.sleep(WAIT_STEP_MILLIS)
            }
            @OptIn(ExperimentalCoroutinesApi::class)
            val succeeded = other.getCompleted()
            if (succeeded) return
        }
        manual(id, check)
    }

    private fun finish(id: AccountId, mine: CompletableDeferred<Boolean>, succeeded: Boolean) {
        if (succeeded) successes[id] = now()
        running.remove(id, mine)
        mine.complete(succeeded)
    }

    private companion object {
        const val BUFFER = 16
        const val WAIT_STEP_MILLIS = 50L
    }
}

/** [delegate] with its Inbox refreshes recorded in [checks]; everything else passes straight through. */
internal class CheckTrackingMailRepository(
    private val delegate: LiveMailRepository,
    private val checks: UtInboxChecks,
) : LiveMailRepository by delegate {
    override fun refresh(account: AccountId, folder: String?) = tracked(account, folder) {
        delegate.refresh(account, folder)
    }

    override fun refresh(account: AccountId, folder: String?, operation: MailOperation) = tracked(account, folder) {
        delegate.refresh(account, folder, operation)
    }

    override fun refreshStartup(account: AccountId, operation: MailOperation) =
        checks.startUp(account, operation::ensureActive) { delegate.refreshStartup(account, operation) }

    private fun tracked(account: AccountId, folder: String?, refresh: () -> Unit) {
        if (folder != null && folder == delegate.folderWithRole(account, FolderRole.INBOX)?.id) {
            checks.manual(account, refresh)
        } else {
            refresh()
        }
    }
}
