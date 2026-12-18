package net.thunderbird.app.ubuntutouch

import com.fsck.k9.job.SyncScheduler
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.feature.account.AccountId

/**
 * Periodic mail check driven by a coroutine timer in [scope]. Ubuntu Touch suspends background apps, so checks only
 * run while the app is alive in the foreground. Each account uses its own interval, by default
 * `automaticCheckIntervalMinutes`; the host passes [intervalMinutes] to use the stored setting. A value of zero or
 * less means never, as with Thunderbird's WorkManager scheduler.
 */
internal class UtSyncScheduler(
    private val scope: CoroutineScope,
    private val lastSyncTime: (LegacyAccount) -> Long = { 0L },
    private val intervalMinutes: (LegacyAccount) -> Int = { it.automaticCheckIntervalMinutes },
    private val now: () -> Long = System::currentTimeMillis,
    private val sync: suspend (LegacyAccount) -> Unit,
) : SyncScheduler {
    private val jobs = ConcurrentHashMap<AccountId, Job>()

    override fun scheduleMailSync(account: LegacyAccount) {
        cancelMailSync(account)
        val minutes = intervalMinutes(account)
        if (minutes <= 0) return
        val interval = minutes.minutes
        val initialDelay = initialDelayMillis(lastSyncTime(account), interval.inWholeMilliseconds)
        jobs[account.id] = scope.launch {
            delay(initialDelay)
            while (isActive) {
                try {
                    sync(account)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // A failed check is retried at the next interval.
                }
                delay(interval)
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

    private fun initialDelayMillis(last: Long, intervalMillis: Long): Long {
        val current = now()
        val next = last + intervalMillis
        return if (last > current || next <= current) 0L else next - current
    }
}
