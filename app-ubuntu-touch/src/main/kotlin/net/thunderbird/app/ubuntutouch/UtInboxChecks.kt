package net.thunderbird.app.ubuntutouch

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderRole

/**
 * Which account's Inbox is being checked now and when each was last checked successfully. The automatic timer, the
 * start-up sync and a manual refresh all pass through here, so the timer never repeats a check already in flight.
 *
 * It also holds the accounts whose credentials a server refused. Automatic checks of those stop until [rearm] (the
 * credentials changed), a successful refresh by hand, or a restart: this is kept in memory only.
 */
internal class UtInboxChecks(private val now: () -> Long = System::currentTimeMillis) {
    private val running = ConcurrentHashMap<AccountId, CompletableDeferred<Throwable?>>()
    private val successes = ConcurrentHashMap<AccountId, Long>()
    private val finished = MutableSharedFlow<AccountId>(extraBufferCapacity = BUFFER)

    private val refused = MutableStateFlow<Map<AccountId, Throwable>>(emptyMap())
    private val generations = ConcurrentHashMap<AccountId, Int>()
    private val newlyRefused = MutableSharedFlow<AccountId>(extraBufferCapacity = BUFFER)

    /** The accounts not to be checked automatically, with the refusal that stopped each. */
    val stopped: StateFlow<Map<AccountId, Throwable>> = refused.asStateFlow()

    /** Emits when an automatic check stops an account, once for each stop; the screen then offers the fix. */
    val automaticRefusals: SharedFlow<AccountId> = newlyRefused.asSharedFlow()

    /** [id]'s credentials changed: check it again, and ignore what a check still running with the old ones says. */
    fun rearm(id: AccountId) {
        generations.merge(id, 1, Int::plus)
        refused.update { it - id }
    }

    /** A refresh by hand that is not an Inbox check: its success or refusal still says whether to go on. */
    fun observed(id: AccountId, refresh: () -> Unit) {
        val generation = generation(id)
        record(id, generation, outcomeOf(refresh))?.let { throw it }
    }

    /** An account whose automatic check has just ended, so its cached mail may have changed. */
    val automaticallyChecked: SharedFlow<AccountId> = finished.asSharedFlow()

    /** The time of the last successful check, or 0 when there has been none since the app started. */
    fun lastSuccess(id: AccountId): Long = successes[id] ?: 0L

    /**
     * The timer's check, skipped for a stopped account. When a check of [id] is already running, waits for it and
     * takes its outcome instead of running [check]; a failure is thrown so that the timer backs off.
     */
    suspend fun automatic(id: AccountId, check: suspend () -> Unit) {
        if (id in refused.value) return
        val mine = CompletableDeferred<Throwable?>()
        val other = running.putIfAbsent(id, mine)
        if (other != null) {
            other.await()?.let { throw IllegalStateException("The mail check already running failed", it) }
            return
        }
        val generation = generation(id)
        var failure: Throwable? = null
        try {
            check()
        } catch (@Suppress("TooGenericExceptionCaught") thrown: Throwable) {
            failure = thrown
            throw thrown
        } finally {
            val wasStopped = id in refused.value
            finish(id, mine, generation, failure)
            if (!wasStopped && id in refused.value) newlyRefused.tryEmit(id)
            finished.tryEmit(id)
        }
    }

    /** A manual refresh: it always runs, because the user asked for the server's state as of now. */
    fun manual(id: AccountId, check: () -> Unit) {
        val mine = CompletableDeferred<Throwable?>()
        // When another check holds the place, this one only records its own outcome.
        running.putIfAbsent(id, mine)
        val generation = generation(id)
        val failure = outcomeOf(check)
        finish(id, mine, generation, failure)
        failure?.let { throw it }
    }

    /**
     * The start-up sync: it races the first automatic check, so it waits for one already running and only runs
     * [check] if that one failed. It is not the user asking, so a refused password is reported without logging in
     * again. Blocking; [ensureActive] lets the user cancel the wait.
     */
    fun startUp(id: AccountId, ensureActive: () -> Unit, check: () -> Unit) {
        val other = running[id]
        if (other != null) {
            while (!other.isCompleted) {
                ensureActive()
                Thread.sleep(WAIT_STEP_MILLIS)
            }
            @OptIn(ExperimentalCoroutinesApi::class)
            if (other.getCompleted() == null) return
        }
        refused.value[id]?.let { throw IllegalStateException("The saved credentials were refused", it) }
        manual(id, check)
    }

    private fun generation(id: AccountId): Int = generations[id] ?: 0

    private fun outcomeOf(block: () -> Unit): Throwable? = runCatching(block).exceptionOrNull()

    private fun record(id: AccountId, generation: Int, failure: Throwable?): Throwable? {
        if (failure == null) {
            refused.update { it - id }
        } else if (failure.isAuthenticationFailure() && generation == generation(id)) {
            refused.update { it + (id to failure) }
        }
        return failure
    }

    private fun finish(id: AccountId, mine: CompletableDeferred<Throwable?>, generation: Int, failure: Throwable?) {
        if (failure == null) successes[id] = now()
        record(id, generation, failure)
        running.remove(id, mine)
        mine.complete(failure)
    }

    private companion object {
        const val BUFFER = 16
        const val WAIT_STEP_MILLIS = 50L
    }
}

/** [delegate] with its refreshes recorded in [checks]; everything else passes straight through. */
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
            checks.observed(account, refresh)
        }
    }
}
