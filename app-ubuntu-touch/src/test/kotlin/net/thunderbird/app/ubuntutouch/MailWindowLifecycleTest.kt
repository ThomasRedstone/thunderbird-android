package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MailWindowLifecycleTest {
    @Test
    fun `close waits for save and duplicate requests do not exit twice`() = runTest {
        val saved = CompletableDeferred<Boolean>()
        var exits = 0
        var backgrounds = 0
        val testSubject = MailWindowLifecycle(backgroundScope)
        testSubject.register({ saved.await() }, { backgrounds++ })
        testSubject.requestClose { exits++ }
        testSubject.requestClose { exits++ }
        testSubject.background()
        runCurrent()
        assertThat(exits).isEqualTo(0)
        assertThat(backgrounds).isEqualTo(0)
        saved.complete(true)
        runCurrent()
        assertThat(exits).isEqualTo(1)
    }

    @Test
    fun `watchers hear the window leave and return`() = runTest {
        val heard = mutableListOf<Boolean>()
        val testSubject = MailWindowLifecycle(backgroundScope)
        testSubject.watchForeground { heard += it }
        testSubject.background()
        testSubject.foreground()
        assertThat(heard).containsExactly(false, true)
    }

    @Test
    fun `transition watchers hear the cause, and resume watchers the gap`() = runTest {
        val heard = mutableListOf<Pair<Boolean, LifecycleCause>>()
        val gaps = mutableListOf<ClockGap>()
        val testSubject = MailWindowLifecycle(backgroundScope)
        testSubject.watchTransitions { foreground, cause -> heard += foreground to cause }
        testSubject.watchResume { gaps += it }
        testSubject.background(LifecycleCause.ICONIFIED)
        testSubject.foreground()
        testSubject.resumed(ClockGap(ClockGap.Kind.SUSPEND, 60))
        assertThat(heard).containsExactly(false to LifecycleCause.ICONIFIED, true to LifecycleCause.FOCUS_GAINED)
        assertThat(gaps).containsExactly(ClockGap(ClockGap.Kind.SUSPEND, 60))
    }

    @Test
    fun `failed save prevents exit and allows retry while removed editors are ignored`() = runTest {
        var saved = false
        var exits = 0
        var backgrounds = 0
        val testSubject = MailWindowLifecycle(backgroundScope)
        testSubject.register({ saved }, { backgrounds++ })
        testSubject.register({ error("Disposed editor") }, { error("Disposed editor") }).close()
        testSubject.background()
        assertThat(backgrounds).isEqualTo(1)
        testSubject.requestClose { exits++ }
        runCurrent()
        assertThat(exits).isEqualTo(0)
        saved = true
        testSubject.requestClose { exits++ }
        runCurrent()
        assertThat(exits).isEqualTo(1)
    }

    private var screenOn = true
    private val screen = ScreenState { screenOn }

    @Test
    fun `the screen going off with the window shown is the background, and lit again the foreground`() = runTest {
        val heard = mutableListOf<Pair<Boolean, LifecycleCause>>()
        var backgrounds = 0
        val testSubject = MailWindowLifecycle(backgroundScope, screen, screenPollMillis = 5_000)
        testSubject.watchTransitions { foreground, cause -> heard += foreground to cause }
        testSubject.register({ true }, { backgrounds++ })
        testSubject.checkScreen()

        screenOn = false
        advanceTimeBy(5_001)
        assertThat(testSubject.inForeground).isFalse()
        screenOn = true
        advanceTimeBy(5_000)

        assertThat(heard).containsExactly(false to LifecycleCause.SCREEN_OFF, true to LifecycleCause.SCREEN_ON)
        assertThat(backgrounds).isEqualTo(1)
        assertThat(testSubject.inForeground).isTrue()
    }

    @Test
    fun `a window that gains focus behind a dark screen stays in the background`() = runTest {
        val heard = mutableListOf<Pair<Boolean, LifecycleCause>>()
        val watchers = mutableListOf<Boolean>()
        screenOn = false
        val testSubject = MailWindowLifecycle(backgroundScope, screen)
        testSubject.watchTransitions { foreground, cause -> heard += foreground to cause }
        testSubject.watchForeground { watchers += it }

        testSubject.checkScreen()
        testSubject.foreground(LifecycleCause.FOCUS_GAINED)
        testSubject.background(LifecycleCause.FOCUS_LOST)
        testSubject.foreground(LifecycleCause.FOCUS_GAINED)

        assertThat(heard).containsExactly(false to LifecycleCause.SCREEN_OFF)
        assertThat(watchers).containsExactly(false)
        assertThat(testSubject.inForeground).isFalse()
    }

    @Test
    fun `a window returning after the screen went off while it was hidden is in the background`() = runTest {
        val heard = mutableListOf<Pair<Boolean, LifecycleCause>>()
        val testSubject = MailWindowLifecycle(backgroundScope, screen)
        testSubject.watchTransitions { foreground, cause -> heard += foreground to cause }

        testSubject.background(LifecycleCause.FOCUS_LOST)
        screenOn = false
        testSubject.checkScreen()
        testSubject.foreground(LifecycleCause.FOCUS_GAINED)
        screenOn = true
        testSubject.checkScreen()

        assertThat(heard).containsExactly(
            false to LifecycleCause.FOCUS_LOST,
            true to LifecycleCause.SCREEN_ON,
        )
    }

    @Test
    fun `the window leaving while the screen is off reports nothing more`() = runTest {
        val heard = mutableListOf<Pair<Boolean, LifecycleCause>>()
        val testSubject = MailWindowLifecycle(backgroundScope, screen)
        testSubject.watchTransitions { foreground, cause -> heard += foreground to cause }

        screenOn = false
        testSubject.checkScreen()
        testSubject.background(LifecycleCause.ICONIFIED)
        screenOn = true
        testSubject.checkScreen()
        testSubject.foreground(LifecycleCause.DEICONIFIED)

        assertThat(heard).containsExactly(
            false to LifecycleCause.SCREEN_OFF,
            true to LifecycleCause.DEICONIFIED,
        )
    }

    @Test
    fun `a hidden window does not read the screen on a timer`() = runTest {
        var reads = 0
        val screen = ScreenState {
            reads++
            true
        }
        val testSubject = MailWindowLifecycle(backgroundScope, screen, screenPollMillis = 1_000)
        testSubject.checkScreen()
        advanceTimeBy(3_500)
        val whileShown = reads

        testSubject.background()
        advanceTimeBy(10_000)

        assertThat(whileShown).isEqualTo(4)
        assertThat(reads).isEqualTo(4)
    }
}
