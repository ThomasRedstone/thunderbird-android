package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import com.fsck.k9.mail.AuthenticationFailedException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.thunderbird.app.ubuntutouch.ui.FakeLiveMailRepository
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UtInboxChecksTest {
    private val id = AccountIdFactory.create()
    private val checks = UtInboxChecks { 42L }

    @Test
    fun `the timer joins a check already running instead of starting another`() = runTest {
        val release = CompletableDeferred<Unit>()
        var runs = 0
        val first = launch {
            checks.automatic(id) {
                runs++
                release.await()
            }
        }
        runCurrent()
        val second = launch { checks.automatic(id) { runs++ } }
        runCurrent()
        assertThat(second.isCompleted).isFalse()
        release.complete(Unit)
        runCurrent()
        assertThat(first.isCompleted && second.isCompleted).isTrue()
        assertThat(runs).isEqualTo(1)
        assertThat(checks.lastSuccess(id)).isEqualTo(42L)
    }

    @Test
    fun `an automatic check is announced when it ends and a manual one is not`() = runTest {
        val announced = mutableListOf<AccountId>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            checks.automaticallyChecked.toList(announced)
        }
        checks.manual(id) {}
        checks.automatic(id) {}
        assertThat(announced).containsExactly(id)
    }

    @Test
    fun `the start-up sync waits for a running check and does not repeat it`() {
        assertThat(startUpRuns(runningCheckFails = false)).isEqualTo(0)
    }

    @Test
    fun `the start-up sync runs itself when the running check failed, even after an earlier success`() {
        checks.manual(id) {}
        assertThat(startUpRuns(runningCheckFails = true)).isEqualTo(1)
    }

    @Test
    fun `the timer waits for a manual refresh in flight instead of starting a second check`() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val manual = thread {
            checks.manual(id) {
                started.countDown()
                check(release.await(5, TimeUnit.SECONDS))
            }
        }
        check(started.await(5, TimeUnit.SECONDS))
        var runs = 0
        runTest {
            val timer = launch { checks.automatic(id) { runs++ } }
            runCurrent()
            assertThat(timer.isCompleted).isFalse()
            release.countDown()
            manual.join()
            timer.join()
        }
        assertThat(runs).isEqualTo(0)
    }

    @Test
    fun `only an Inbox refresh counts as a check of the account`() {
        val fake = FakeLiveMailRepository()
        val succeeding = object : LiveMailRepository by fake {
            override fun refresh(account: AccountId, folder: String?) = Unit
        }
        val testSubject = CheckTrackingMailRepository(succeeding, checks)
        testSubject.refresh(id, "Elsewhere")
        assertThat(checks.lastSuccess(id)).isEqualTo(0L)
        testSubject.refresh(id, fake.folder.id)
        assertThat(checks.lastSuccess(id)).isEqualTo(42L)
    }

    @Test
    fun `the start-up sync does not log in again after the timer was refused`() = runTest {
        runCatching { checks.automatic(id) { throw AuthenticationFailedException("rejected") } }
        var runs = 0
        val failure = runCatching { checks.startUp(id, ensureActive = {}) { runs++ } }.exceptionOrNull()
        assertThat(runs).isEqualTo(0)
        assertThat(failure?.isAuthenticationFailure()).isEqualTo(true)
    }

    @Test
    fun `a refresh of another folder that succeeds re-arms and a refused one stops`() {
        var failure: Exception? = AuthenticationFailedException("rejected")
        val delegate = object : LiveMailRepository by FakeLiveMailRepository() {
            override fun refresh(account: AccountId, folder: String?) {
                failure?.let { throw it }
            }
        }
        val testSubject = CheckTrackingMailRepository(delegate, checks)
        val thrown = runCatching { testSubject.refresh(id, null) }.exceptionOrNull()
        assertThat(thrown).isEqualTo(failure)
        assertThat(checks.stopped.value.keys).isEqualTo(setOf(id))
        failure = null
        testSubject.refresh(id, "Elsewhere")
        assertThat(checks.stopped.value.keys).isEqualTo(emptySet())
        assertThat(checks.lastSuccess(id)).isEqualTo(0L)
    }

    @Test
    fun `a timer joining a check that is refused learns it was a refusal, so it does not back off`() = runTest {
        val release = CompletableDeferred<Unit>()
        val first = launch {
            runCatching {
                checks.automatic(id) {
                    release.await()
                    throw AuthenticationFailedException("rejected")
                }
            }
        }
        runCurrent()
        var joined: Throwable? = null
        val second = launch { joined = runCatching { checks.automatic(id) {} }.exceptionOrNull() }
        runCurrent()
        release.complete(Unit)
        first.join()
        second.join()
        assertThat(joined?.isAuthenticationFailure()).isEqualTo(true)
    }

    /** Runs a start-up sync behind a check held open on another thread; answers how often the start-up sync ran. */
    private fun startUpRuns(runningCheckFails: Boolean): Int {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val running = thread {
            runCatching {
                checks.manual(id) {
                    started.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                    check(!runningCheckFails) { "offline" }
                }
            }
        }
        check(started.await(5, TimeUnit.SECONDS))
        var runs = 0
        var waited = false
        // The first look at the operation proves the start-up sync is waiting, so only then is the check released.
        checks.startUp(
            id,
            ensureActive = {
                waited = true
                release.countDown()
            },
        ) { runs++ }
        release.countDown()
        running.join()
        assertThat(waited).isTrue()
        return runs
    }
}
