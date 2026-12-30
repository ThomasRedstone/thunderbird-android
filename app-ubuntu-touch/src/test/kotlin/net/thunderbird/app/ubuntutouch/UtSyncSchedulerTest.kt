package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UtSyncSchedulerTest {
    private val minute = 60_000L

    // A real clock is far from zero, which is what "never synced" means.
    private val epoch = 1_000_000 * minute
    private val synced = mutableListOf<LegacyAccount>()

    private fun account(minutes: Int) =
        folderDefaultsAccount(AccountIdFactory.create()).copy(automaticCheckIntervalMinutes = minutes)

    private fun TestScope.scheduler(last: Long = 0L) =
        UtSyncScheduler(this, lastSyncTime = { last }, now = { testScheduler.currentTime }) { synced += it }

    @Test
    fun `syncs at the account interval and repeats`() = runTest {
        val a = account(15)
        val s = scheduler(last = 0L)
        // last sync at time 0 == now: first check one interval later
        s.scheduleMailSync(a)
        advanceTimeBy(14 * minute)
        runCurrent()
        assertThat(synced).isEmpty()
        advanceTimeBy(minute)
        runCurrent()
        assertThat(synced).containsExactly(a)
        advanceTimeBy(15 * minute)
        runCurrent()
        assertThat(synced).containsExactly(a, a)
        s.cancelAllMailSync()
    }

    @Test
    fun `interval of zero or less never schedules`() = runTest {
        val s = scheduler()
        s.scheduleMailSync(account(0))
        s.scheduleMailSync(account(-1))
        advanceTimeBy(100 * minute)
        runCurrent()
        assertThat(synced).isEmpty()
    }

    @Test
    fun `cancel stops one account and rescheduling replaces the timer`() = runTest {
        val a = account(10)
        val b = account(10)
        val s = scheduler()
        s.scheduleMailSync(a)
        s.scheduleMailSync(b)
        s.cancelMailSync(a)
        s.scheduleMailSync(b)
        advanceTimeBy(10 * minute)
        runCurrent()
        assertThat(synced).containsExactly(b)
        s.cancelAllMailSync()
        advanceTimeBy(30 * minute)
        runCurrent()
        assertThat(synced).containsExactly(b)
    }

    @Test
    fun `a failed check does not stop the timer`() = runTest {
        val a = account(5)
        var calls = 0
        val s = UtSyncScheduler(this, lastSyncTime = { 0L }, now = { testScheduler.currentTime }) {
            calls++
            error("offline")
        }
        s.scheduleMailSync(a)
        // Due at five minutes, then retried one minute later and two minutes after that.
        advanceTimeBy(10 * minute)
        runCurrent()
        assertThat(calls).isEqualTo(3)
        s.cancelAllMailSync()
    }

    @Test
    fun `failures back off up to the interval and a success returns to it`() = runTest {
        advanceTimeBy(epoch)
        var online = false
        val times = mutableListOf<Long>()
        val s = UtSyncScheduler(this, now = { testScheduler.currentTime }, staleAfter = 2.minutes) {
            times += (testScheduler.currentTime - epoch) / minute
            check(online) { "offline" }
        }
        s.scheduleMailSync(account(15))
        advanceTimeBy(45 * minute)
        runCurrent()
        assertThat(times).containsExactly(0L, 1L, 3L, 7L, 15L, 30L, 45L)
        times.clear()
        online = true
        advanceTimeBy(30 * minute)
        runCurrent()
        assertThat(times).containsExactly(60L, 75L)
        times.clear()
        online = false
        advanceTimeBy(18 * minute)
        runCurrent()
        // The success cleared the count: the next failure waits one minute again.
        assertThat(times).containsExactly(90L, 91L, 93L)
        s.cancelAllMailSync()
    }

    @Test
    fun `rescheduling does not retry before the back-off ends`() = runTest {
        advanceTimeBy(epoch)
        var calls = 0
        val a = account(15)
        val s = UtSyncScheduler(this, now = { testScheduler.currentTime }, staleAfter = 2.minutes) {
            calls++
            error("offline")
        }
        s.scheduleMailSync(a)
        runCurrent()
        s.cancelAllMailSync()
        s.scheduleMailSync(a)
        advanceTimeBy(minute - 1)
        runCurrent()
        assertThat(calls).isEqualTo(1)
        advanceTimeBy(1)
        runCurrent()
        assertThat(calls).isEqualTo(2)
        s.cancelAllMailSync()
    }

    @Test
    fun `a stale account is checked as soon as it is scheduled and a fresh one waits out its interval`() = runTest {
        advanceTimeBy(100 * minute)
        val stale = account(15)
        val fresh = account(15)
        val s = UtSyncScheduler(
            this,
            lastSyncTime = { (if (it.id == stale.id) 98L else 99L) * minute },
            now = { testScheduler.currentTime },
            staleAfter = 2.minutes,
        ) { synced += it }
        s.scheduleMailSync(stale)
        s.scheduleMailSync(fresh)
        runCurrent()
        assertThat(synced).containsExactly(stale)
        advanceTimeBy(14 * minute)
        runCurrent()
        assertThat(synced).containsExactly(stale, fresh)
        s.cancelAllMailSync()
    }
}
