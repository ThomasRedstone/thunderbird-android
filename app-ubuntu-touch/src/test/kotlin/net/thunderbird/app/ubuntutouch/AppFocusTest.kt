package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import java.awt.Dialog
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.Window
import java.awt.event.WindowEvent
import kotlinx.coroutines.test.runTest
import org.junit.Assume.assumeFalse
import org.junit.Test

class AppFocusTest {
    @Test
    fun `only focus leaving for something outside the application is leaving it`() = runTest {
        assumeFalse(GraphicsEnvironment.isHeadless())
        val main = Frame()
        val dialog = Dialog(main)
        try {
            var saves = 0
            val foreground = mutableListOf<Boolean>()
            val lifecycle = MailWindowLifecycle(backgroundScope)
            lifecycle.watchForeground { foreground += it }
            lifecycle.register(save = { true }, background = { saves++ })
            val testSubject = AppFocus(lifecycle).listener
            fun focus(source: Window, id: Int, opposite: Window?) =
                testSubject.eventDispatched(WindowEvent(source, id, opposite))

            focus(main, WindowEvent.WINDOW_LOST_FOCUS, dialog)
            focus(dialog, WindowEvent.WINDOW_GAINED_FOCUS, main)
            assertThat(saves to foreground.toList().distinct()).isEqualTo(0 to listOf(true))

            // Leaving from the dialog, and coming back to it: the main window hears neither.
            focus(dialog, WindowEvent.WINDOW_LOST_FOCUS, null)
            focus(dialog, WindowEvent.WINDOW_GAINED_FOCUS, null)
            assertThat(foreground).containsExactly(true, false, true)
            assertThat(saves).isEqualTo(1)
        } finally {
            dialog.dispose()
            main.dispose()
        }
    }

    @Test
    fun `minimising leaves the foreground once, whether or not focus said so first`() = runTest {
        assumeFalse(GraphicsEnvironment.isHeadless())
        val main = Frame()
        try {
            val heard = mutableListOf<Pair<Boolean, LifecycleCause>>()
            val lifecycle = MailWindowLifecycle(backgroundScope)
            lifecycle.watchTransitions { foreground, cause -> heard += foreground to cause }
            val testSubject = AppFocus(lifecycle).listener
            fun send(id: Int) = testSubject.eventDispatched(WindowEvent(main, id, null))

            // Mir sets WM_STATE Iconic with no focus change: the state change alone is leaving.
            send(WindowEvent.WINDOW_ICONIFIED)
            send(WindowEvent.WINDOW_DEICONIFIED)
            send(WindowEvent.WINDOW_GAINED_FOCUS)
            // Focus goes first, then the window is minimised: one departure, not two.
            send(WindowEvent.WINDOW_LOST_FOCUS)
            send(WindowEvent.WINDOW_ICONIFIED)
            send(WindowEvent.WINDOW_DEICONIFIED)

            assertThat(heard).containsExactly(
                false to LifecycleCause.ICONIFIED,
                true to LifecycleCause.DEICONIFIED,
                true to LifecycleCause.FOCUS_GAINED,
                false to LifecycleCause.FOCUS_LOST,
                true to LifecycleCause.DEICONIFIED,
            )
        } finally {
            main.dispose()
        }
    }
}
