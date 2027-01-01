package net.thunderbird.app.ubuntutouch

import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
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
) : AutoCloseable {
    // A freshly started app is in the foreground; the window reports only the changes after that.
    private val foreground = MutableStateFlow(true)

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
            combine(foreground, accounts, settingsChanged, checks.stopped, resumes) { shown, ids, _, stopped, resumed ->
                val wanted = if (shown) ids.filterNot(stopped::containsKey).mapNotNull(account) else emptyList()
                wanted to resumed
            }.collect { (wanted, resumed) ->
                if (resumed != resumesSeen) {
                    resumesSeen = resumed
                    timers.values.forEach { scheduler.cancelMailSync(it.second) }
                    timers.clear()
                }
                val ids = wanted.map { it.id }.toSet()
                timers.keys.filterNot(ids::contains).forEach { id ->
                    timers.remove(id)?.let { scheduler.cancelMailSync(it.second) }
                }
                wanted.filter { timers[it.id]?.first != period(it) }.forEach {
                    timers[it.id] = period(it) to it
                    scheduler.scheduleMailSync(it)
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

    private suspend fun run(id: AccountId) = checks.automatic(id) {
        val operation = MailOperation()
        operations += operation
        try {
            withContext(io) {
                check(id, operation)
                operation.ensureActive()
            }
        } catch (@Suppress("TooGenericExceptionCaught") exception: Exception) {
            // However the closed connection surfaced, this was our own cancel and not the server's failure.
            if (operation.cancellationRequested) throw MailOperationCancelledException()
            throw exception
        } finally {
            operations -= operation
        }
    }
}
