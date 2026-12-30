package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Moving to the formatted-view helper's window is not leaving the app; leaving from it is. */
class HelperFocusTest {
    private class Rig(scope: CoroutineScope) {
        val foreground = mutableListOf<Boolean>()
        var saves = 0
        var now = 0L
        val posted = mutableListOf<Runnable>()
        val lifecycle = MailWindowLifecycle(scope).apply {
            watchForeground { foreground += it }
            register(save = { true }, background = { saves++ })
        }
        val focus = AppFocus(lifecycle, post = { posted += it }, nanoTime = { now })

        /** Runs what the helper's reader thread handed to the AWT thread. */
        fun deliver() {
            posted.toList().also { posted.clear() }.forEach(Runnable::run)
        }

        fun helper(report: HelperWindowFocus.() -> Unit) {
            focus.helper.report()
            deliver()
        }

        val backgrounds get() = foreground.count { !it }
    }

    @Test
    fun `focus moving to the helper as it opens is not leaving`() = runTest {
        val rig = Rig(backgroundScope)
        rig.focus.windowGainedFocus()
        rig.helper { started() }

        rig.focus.focusLeftOurWindows()
        rig.helper { active(true) }

        assertThat(rig.foreground).containsExactly(true, true)
        assertThat(rig.saves).isEqualTo(0)
    }

    @Test
    fun `focus leaving while the helper has focus is not leaving`() = runTest {
        val rig = Rig(backgroundScope)
        rig.helper { started() }
        rig.helper { active(true) }
        rig.now = 60_000_000_000L

        rig.focus.focusLeftOurWindows()

        assertThat(rig.backgrounds).isEqualTo(0)
    }

    @Test
    fun `leaving the app from the helper is leaving`() = runTest {
        val rig = Rig(backgroundScope)
        rig.focus.windowGainedFocus()
        rig.helper { started() }
        rig.focus.focusLeftOurWindows()
        rig.helper { active(true) }

        rig.helper { active(false) }

        assertThat(rig.foreground).containsExactly(true, true, false)
        assertThat(rig.saves).isEqualTo(1)
    }

    @Test
    fun `focus coming back from the helper is not leaving, in either order`() = runTest {
        // The mail window gains focus before the helper reports losing it.
        val first = Rig(backgroundScope)
        first.helper { started() }
        first.focus.focusLeftOurWindows()
        first.helper { active(true) }
        first.focus.windowGainedFocus()
        first.helper { active(false) }
        assertThat(first.backgrounds).isEqualTo(0)

        // Close was tapped, so the helper's report comes first.
        val second = Rig(backgroundScope)
        second.helper { started() }
        second.focus.focusLeftOurWindows()
        second.helper { active(true) }
        second.helper { closing() }
        second.helper { active(false) }
        second.helper { ended() }
        second.focus.windowGainedFocus()
        assertThat(second.backgrounds).isEqualTo(0)
        assertThat(second.saves).isEqualTo(0)
    }

    @Test
    fun `without a helper, or once it has ended, focus leaving is leaving`() = runTest {
        val rig = Rig(backgroundScope)
        rig.focus.focusLeftOurWindows()
        assertThat(rig.backgrounds).isEqualTo(1)

        rig.focus.windowGainedFocus()
        rig.helper { started() }
        rig.helper { active(true) }
        rig.helper { ended() }
        rig.focus.focusLeftOurWindows()

        assertThat(rig.backgrounds).isEqualTo(2)
        assertThat(rig.saves).isEqualTo(2)
    }

    @Test
    fun `a helper whose window never takes focus stops covering focus leaving`() = runTest {
        val rig = Rig(backgroundScope)
        rig.helper { started() }
        rig.now = 16_000_000_000L

        rig.focus.focusLeftOurWindows()

        assertThat(rig.backgrounds).isEqualTo(1)
    }

    @Test
    fun `the helper's reports reach the lifecycle only through the AWT thread`() = runTest {
        val rig = Rig(backgroundScope)
        rig.focus.helper.started()
        rig.focus.helper.active(true)
        assertThat(rig.foreground).isEmpty()

        rig.deliver()

        assertThat(rig.foreground).containsExactly(true)
    }
}
