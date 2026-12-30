package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UtForegroundSyncTest {
    private val id = AccountIdFactory.create()
    private val settingsChanged = MutableStateFlow(0)
    private var interval = 15
    private val checked = mutableListOf<Long>()
    private var onCheck: (MailOperation) -> Unit = {}

    private fun TestScope.foregroundSync(checks: UtInboxChecks = inboxChecks()): UtForegroundSync {
        val dispatcher = StandardTestDispatcher(testScheduler)
        return UtForegroundSync(
            scope = CoroutineScope(dispatcher),
            accounts = MutableStateFlow(listOf(id)),
            settingsChanged = settingsChanged,
            account = { folderDefaultsAccount(it).copy(automaticCheckIntervalMinutes = interval) },
            checks = checks,
            check = { _, operation ->
                checked += testScheduler.currentTime / MINUTE
                onCheck(operation)
            },
            io = dispatcher,
            now = { EPOCH + testScheduler.currentTime },
        )
    }

    private fun TestScope.inboxChecks() = UtInboxChecks { EPOCH + testScheduler.currentTime }

    private fun TestScope.wait(minutes: Int) {
        advanceTimeBy(minutes * MINUTE)
        runCurrent()
    }

    @Test
    fun `checks at launch and then on the account interval`() = runTest {
        foregroundSync().use {
            runCurrent()
            assertThat(checked).containsExactly(0L)
            wait(30)
            assertThat(checked).containsExactly(0L, 15L, 30L)
        }
    }

    @Test
    fun `no checks in the background, and a stale account is checked at once on return`() = runTest {
        foregroundSync().use { testSubject ->
            runCurrent()
            testSubject.background()
            wait(60)
            assertThat(checked).containsExactly(0L)
            testSubject.foreground()
            runCurrent()
            assertThat(checked).containsExactly(0L, 60L)
        }
    }

    @Test
    fun `a quick return does not check again until the interval is due`() = runTest {
        foregroundSync().use { testSubject ->
            runCurrent()
            testSubject.background()
            wait(1)
            testSubject.foreground()
            runCurrent()
            assertThat(checked).containsExactly(0L)
            wait(14)
            assertThat(checked).containsExactly(0L, 15L)
        }
    }

    @Test
    fun `interval never means no checks`() = runTest {
        interval = 0
        foregroundSync().use { testSubject ->
            wait(60)
            testSubject.background()
            testSubject.foreground()
            wait(60)
            assertThat(checked).containsExactly()
        }
    }

    @Test
    fun `a changed interval takes effect without restarting the app`() = runTest {
        interval = 0
        foregroundSync().use {
            runCurrent()
            interval = 15
            settingsChanged.value++
            runCurrent()
            wait(15)
            assertThat(checked).containsExactly(0L, 15L)
        }
    }

    @Test
    fun `going to the background cancels the check in flight, which is not counted as a failure`() = runTest {
        val checks = inboxChecks()
        var cancelled = false
        foregroundSync(checks).use { testSubject ->
            onCheck = { operation ->
                onCheck = {}
                testSubject.background()
                cancelled = operation.cancellationRequested
                throw IOException("Socket closed")
            }
            runCurrent()
            testSubject.foreground()
            runCurrent()
            assertThat(cancelled).isTrue()
            assertThat(checked).containsExactly(0L, 0L)
            assertThat(checks.lastSuccess(id)).isEqualTo(EPOCH)
        }
    }

    private companion object {
        // A real clock is far from zero, which is what "never checked" means.
        const val EPOCH = 1_000_000_000L
        const val MINUTE = 60_000L
    }
}
