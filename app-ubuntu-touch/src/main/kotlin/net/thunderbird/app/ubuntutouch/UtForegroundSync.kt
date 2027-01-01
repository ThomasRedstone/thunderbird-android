package net.thunderbird.app.ubuntutouch

import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.thunderbird.app.ubuntutouch.DiagnosticEntries.MIB
import net.thunderbird.app.ubuntutouch.DiagnosticEntries.checkFinished
import net.thunderbird.app.ubuntutouch.DiagnosticEntries.checkSkipped
import net.thunderbird.app.ubuntutouch.DiagnosticEntries.checkStarted
import net.thunderbird.app.ubuntutouch.DiagnosticEntries.checkTimer
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.feature.account.AccountId

/**
 * On return to the foreground an account is checked at once when its last successful check is at least this old.
 * Two minutes: a glance at another app, a file picker or a notification does not cause a new login each time, while
 * anyone coming back after reading or doing something else sees current mail without waiting out the interval, whose
 * shortest choice is fifteen minutes.
 */
internal val FOREGROUND_STALE_AFTER = 2.minutes

/**
 * Checks each account's Inbox on Thunderbird's `automaticCheckIntervalMinutes` while the window is in the foreground,
 * and not at all while it is not: no wake lock, no suspension exemption. New mail while the app is closed is push's
 * job.
 *
 * [accounts] lists the accounts and [settingsChanged] emits when a stored interval may have changed; either one
 * reschedules. [check] is the engine's blocking Inbox sync, run on [io] with an operation that going to the
 * background cancels, so that a suspended app holds no half-open connection and no account lock.
 *
 * An account in [UtInboxChecks.stopped] has no timer. [signIns] carries each account's credentials and server settings;
 * a change to them re-arms a stopped account.
 *
 * Every timer change and every timer check goes to [diagnostics] (see [DiagnosticEntries]), so that a reading from the
 * phone tells checks that did not run because the app was in the background from checks that ran and were not seen.
 */
@Suppress("LongParameterList") // The app's one wiring point; tests replace the clock, dispatcher and period.
internal class UtForegroundSync(
    private val scope: CoroutineScope,
    private val accounts: Flow<List<AccountId>>,
    settingsChanged: Flow<Any>,
    private val account: (AccountId) -> LegacyAccount?,
    private val checks: UtInboxChecks,
    private val check: (AccountId, MailOperation) -> Unit,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    now: () -> Long = System::currentTimeMillis,
    period: (LegacyAccount) -> Duration = { it.automaticCheckIntervalMinutes.minutes },
    signIns: Flow<Map<AccountId, Any>> = emptyFlow(),
    private val diagnostics: SyncDiagnosticLog = SyncDiagnosticLog.None,
    private val residentBytes: () -> Long? = JvmMemoryControls::residentBytes,
    initiallyForeground: Boolean = true,
) : AutoCloseable {
    private class State(val shown: Boolean, val ids: List<AccountId>, val stopped: Set<AccountId>, val resumes: Int)

    // The account list as last seen: an account is logged by its place in it, never by name.
    @Volatile private var order: List<AccountId> = emptyList()

    // Where the app stands when this is created (a start with the screen off is not in the foreground); the window
    // reports only the changes after that.
    private val foreground = MutableStateFlow(initiallyForeground)

    // Counts resumes after a suspend or freeze: each one restarts every timer (see [resumed]).
    private val resumes = MutableStateFlow(0)
    private val operations = ConcurrentHashMap.newKeySet<MailOperation>()
    private val scheduler = UtSyncScheduler(
        scope,
        lastSyncTime = { checks.lastSuccess(it.id) },
        now = now,
        period = period,
        staleAfter = FOREGROUND_STALE_AFTER,
        sync = { run(it.id) },
    )

    init {
        scope.launch { rearmOnChange(signIns) }
        scope.launch {
            // Only what a timer depends on: an unrelated account edit, or another account stopping, restarts nothing.
            val timers = mutableMapOf<AccountId, Pair<Duration, LegacyAccount>>()
            var resumesSeen = 0
            val reportedStopped = mutableSetOf<AccountId>()
            combine(foreground, accounts, settingsChanged, checks.stopped, resumes) { shown, ids, _, stopped, resumed ->
                State(shown, ids, stopped.keys, resumed)
            }.collect { state ->
                order = state.ids
                val wanted = if (state.shown) {
                    state.ids.filterNot(state.stopped::contains).mapNotNull(account)
                } else {
                    emptyList()
                }
                if (state.resumes != resumesSeen) {
                    resumesSeen = state.resumes
                    timers.forEach { (id, timer) ->
                        scheduler.cancelMailSync(timer.second)
                        logTimer("cancelled", id, "reason" to "resume")
                    }
                    timers.clear()
                }
                val ids = wanted.map { it.id }.toSet()
                timers.keys.filterNot(ids::contains).forEach { id ->
                    timers.remove(id)?.let { scheduler.cancelMailSync(it.second) }
                    val reason = cancelReason(id, state)
                    if (reason == "stopped") reportedStopped += id
                    logTimer("cancelled", id, "reason" to reason)
                }
                reportedStopped.retainAll(state.stopped)
                (state.stopped - reportedStopped).filter(state.ids::contains).forEach { id ->
                    reportedStopped += id
                    logTimer("none", id, "reason" to "stopped")
                }
                wanted.filter { timers[it.id]?.first != period(it) }.forEach {
                    val every = period(it)
                    timers[it.id] = every to it
                    scheduler.scheduleMailSync(it)
                    if (every.isPositive()) {
                        logTimer("armed", it.id, "period" to every)
                    } else {
                        logTimer("none", it.id, "reason" to "never")
                    }
                }
            }
        }
    }

    private suspend fun rearmOnChange(signIns: Flow<Map<AccountId, Any>>) {
        var known = emptyMap<AccountId, Any>()
        signIns.collect { current ->
            current.forEach { (id, signIn) -> if (id in known && known[id] != signIn) checks.rearm(id) }
            known = current
        }
    }

    fun foreground() {
        foreground.value = true
    }

    fun background() {
        foreground.value = false
        operations.forEach { it.cancelIn(scope) }
    }

    /**
     * The process ran again after it stood still without notice (a system suspend with the window focused, or a freeze
     * that came before the window was told it had left). A check in flight then holds a connection the server has
     * long dropped: it is cancelled, and every timer starts again from the last successful check, so an account
     * whose check is stale is checked at once.
     */
    fun resumed() {
        operations.forEach { it.cancelIn(scope) }
        resumes.update { it + 1 }
    }

    override fun close() {
        operations.forEach { it.close() }
        scope.cancel()
    }

    private fun label(id: AccountId) = order.indexOf(id) + 1

    private fun logTimer(state: String, id: AccountId, detail: Pair<String, Any?>) =
        diagnostics.checkTimer(state, label(id), detail)

    private fun cancelReason(id: AccountId, state: State) = when {
        !state.shown -> "background"
        id in state.stopped -> "stopped"
        id !in state.ids -> "removed"
        else -> "unavailable"
    }

    /**
     * One timer check, logged: a start and an end entry (outcome, duration, resident memory) when it runs, a skipped
     * entry when [UtInboxChecks.automatic] does not run it (the account is stopped, or it joined a check already
     * running).
     */
    private suspend fun run(id: AccountId) {
        val account = label(id)
        var ran = false
        try {
            checks.automatic(id) {
                ran = true
                runLogged(id, account)
            }
        } finally {
            if (!ran) diagnostics.checkSkipped(account, if (id in checks.stopped.value) "stopped" else "joined-running")
        }
    }

    private suspend fun runLogged(id: AccountId, account: Int) {
        val operation = MailOperation()
        operations += operation
        val started = System.nanoTime()
        var failure: Exception? = null
        diagnostics.checkStarted(account)
        try {
            withContext(io) {
                check(id, operation)
                operation.ensureActive()
            }
        } catch (@Suppress("TooGenericExceptionCaught") exception: Exception) {
            failure = exception
            // However the closed connection surfaced, this was our own cancel and not the server's failure.
            if (operation.cancellationRequested) throw MailOperationCancelledException()
            throw exception
        } finally {
            operations -= operation
            val cancelled = operation.cancellationRequested || failure is CancellationException
            val millis = (System.nanoTime() - started) / NANOS_PER_MILLI
            diagnostics.checkFinished(account, failure, cancelled, millis, residentBytes()?.div(MIB))
        }
    }

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000L
    }
}
