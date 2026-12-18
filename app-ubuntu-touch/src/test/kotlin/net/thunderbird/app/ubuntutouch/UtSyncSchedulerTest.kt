package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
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
        advanceTimeBy(10 * minute)
        runCurrent()
        assertThat(calls).isEqualTo(2)
        s.cancelAllMailSync()
    }
}
