package net.thunderbird.app.ubuntutouch

import com.fsck.k9.job.SyncScheduler
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.feature.account.AccountId

/**
 * Periodic mail check driven by a coroutine timer in [scope]. Ubuntu Touch suspends background apps, so checks only
 * run while the app is in the foreground; [UtForegroundSync] schedules and cancels them. Each account uses its own
 * [period], by default `automaticCheckIntervalMinutes`. A period of zero or less means never, as with Thunderbird's
 * WorkManager scheduler.
 *
 * A check that throws is retried after [firstRetry], then twice as long each time, never longer than the period. The
 * next success returns to the period. The back-off outlives [cancelMailSync], so leaving and re-entering the app does
 * not retry early. An account whose last check is at least [staleAfter] old is checked as soon as it is scheduled.
 */
@Suppress("LongParameterList") // Every parameter but the first has a default; tests replace the clock.
internal class UtSyncScheduler(
    private val scope: CoroutineScope,
    private val lastSyncTime: (LegacyAccount) -> Long = { 0L },
    private val intervalMinutes: (LegacyAccount) -> Int = { it.automaticCheckIntervalMinutes },
    private val now: () -> Long = System::currentTimeMillis,
    private val period: (LegacyAccount) -> Duration = { intervalMinutes(it).minutes },
    private val staleAfter: Duration = Duration.INFINITE,
    private val firstRetry: Duration = FIRST_RETRY,
    private val sync: suspend (LegacyAccount) -> Unit,
) : SyncScheduler {
    private class Backoff(val failures: Int, val retryAt: Long)

    private val jobs = ConcurrentHashMap<AccountId, Job>()
    private val backoffs = ConcurrentHashMap<AccountId, Backoff>()

    override fun scheduleMailSync(account: LegacyAccount) {
        cancelMailSync(account)
        val interval = period(account)
        if (!interval.isPositive()) return
        val initialDelay = initialDelayMillis(account, interval)
        jobs[account.id] = scope.launch {
            delay(initialDelay)
            while (isActive) {
                delay(check(account, interval))
            }
        }
    }

    override fun cancelMailSync(account: LegacyAccount) {
        jobs.remove(account.id)?.cancel()
    }

    override fun cancelAllMailSync() {
        val all = jobs.values.toList()
        jobs.clear()
        all.forEach { it.cancel() }
    }

    /** Runs one check and answers how long to wait for the next. */
    private suspend fun check(account: LegacyAccount, interval: Duration): Duration = try {
        sync(account)
        backoffs.remove(account.id)
        interval
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: MailOperationCancelledException) {
        // Abandoned because the app went to the background: nothing to back off from.
        minOf(firstRetry, interval)
    } catch (@Suppress("TooGenericExceptionCaught") failure: Exception) {
        // A check cancelled with its timer is not a failure of the server or the network.
        currentCoroutineContext().ensureActive()
        if (failure.isAuthenticationFailure()) {
            // Waiting longer cannot help, and the owner stops this timer. Once re-armed it checks without delay.
            backoffs.remove(account.id)
            interval
        } else {
            backOff(account.id, interval)
        }
    }

    private fun backOff(id: AccountId, interval: Duration): Duration {
        val failures = (backoffs[id]?.failures ?: 0) + 1
        val doubled = firstRetry * (1 shl (failures - 1).coerceAtMost(MAX_DOUBLINGS))
        val wait = minOf(doubled, interval)
        backoffs[id] = Backoff(failures, now() + wait.inWholeMilliseconds)
        return wait
    }

    private fun initialDelayMillis(account: LegacyAccount, interval: Duration): Long {
        val current = now()
        val last = lastSyncTime(account)
        val next = last + interval.inWholeMilliseconds
        val stale = current - last >= staleAfter.inWholeMilliseconds
        val due = if (stale || last > current || next <= current) 0L else next - current
        val backingOff = backoffs[account.id]?.let { it.retryAt - current } ?: 0L
        return maxOf(due, backingOff.coerceAtMost(interval.inWholeMilliseconds))
    }

    private companion object {
        /** Long enough not to hammer a server or an absent network, short enough to recover from a brief drop. */
        val FIRST_RETRY = 1.minutes

        /** Keeps the doubling inside an Int; the period caps the wait long before this. */
        const val MAX_DOUBLINGS = 20
    }
}
