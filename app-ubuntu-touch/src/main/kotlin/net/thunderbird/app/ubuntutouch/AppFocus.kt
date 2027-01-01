package net.thunderbird.app.ubuntutouch

import java.awt.EventQueue
import java.awt.event.AWTEventListener
import java.awt.event.WindowEvent

/** What the formatted-view helper reports about its own window (QtWebEngineMessageViewer), on any thread. */
internal interface HelperWindowFocus {
    /** A helper process has started; its window is about to appear and take focus. */
    fun started()

    /** The helper's window became active (true) or stopped being active (false). */
    fun active(active: Boolean)

    /** The reader tapped the helper's Close: the focus it gives up returns to the mail window. */
    fun closing()

    /** The helper process has ended. */
    fun ended()

    object None : HelperWindowFocus {
        override fun started() = Unit
        override fun active(active: Boolean) = Unit
        override fun closing() = Unit
        override fun ended() = Unit
    }
}

/**
 * Tells [lifecycle] when the application as a whole gains or loses focus. Focus moving between windows of this
 * application (a dialog of our own) is not leaving it: nothing is saved or stopped, since the app will not be
 * suspended. [listener] watches every window, so that leaving for another app while a dialog has focus is still seen.
 *
 * The formatted-view helper is another process, so AWT sees focus moving to its window as leaving the application.
 * While the helper starts or has focus, that is not leaving; the helper's own report that its window is no longer
 * active is, unless the mail window has focus again by then or the reader tapped the helper's Close. Every decision
 * is taken on the AWT thread: [helper] passes the helper's reports there through [post]. No timer is involved, since
 * Lomiri suspends the app once it has left.
 *
 * [listener] also hears window state changes. Mir's X window manager sets WM_STATE Iconic when it minimises or hides
 * the window, which AWT reports as WINDOW_ICONIFIED: that is leaving too, once, if focus has not already said so.
 * Leaving the app sets the X input focus to None (AWT's WINDOW_LOST_FOCUS with no opposite window).
 */
internal class AppFocus(
    private val lifecycle: MailWindowLifecycle,
    private val post: (Runnable) -> Unit = EventQueue::invokeLater,
    private val nanoTime: () -> Long = System::nanoTime,
) {
    private enum class Helper { NONE, STARTING, ACTIVE, INACTIVE, CLOSING }

    private var helperState = Helper.NONE
    private var helperStartedAt = 0L
    private var ownFocused = false

    // What this class last told the lifecycle; a window state change repeats nothing focus has already said.
    private var inForeground = true

    val listener = AWTEventListener { event ->
        if (event !is WindowEvent) return@AWTEventListener
        when (event.id) {
            WindowEvent.WINDOW_GAINED_FOCUS -> windowGainedFocus()

            // AWT names the other window only when it is one of this application's.
            WindowEvent.WINDOW_LOST_FOCUS -> if (event.oppositeWindow == null) focusLeftOurWindows()

            // Mir sets WM_STATE Iconic when it minimises or hides the window; Normal when it shows it again.
            WindowEvent.WINDOW_ICONIFIED -> if (inForeground) leave(LifecycleCause.ICONIFIED)

            WindowEvent.WINDOW_DEICONIFIED -> if (!inForeground) enter(LifecycleCause.DEICONIFIED)
        }
    }

    /** One of our windows has focus. */
    fun windowGainedFocus() {
        ownFocused = true
        enter(LifecycleCause.FOCUS_GAINED)
    }

    /** Focus has gone from our windows to something that is not one of them. */
    fun focusLeftOurWindows() {
        ownFocused = false
        if (!focusGoingToHelper()) leave(LifecycleCause.FOCUS_LOST)
    }

    val helper: HelperWindowFocus = object : HelperWindowFocus {
        override fun started() = post(Runnable { helperStarted() })
        override fun active(active: Boolean) = post(Runnable { helperActive(active) })
        override fun closing() = post(Runnable { helperState = Helper.CLOSING })
        override fun ended() = post(Runnable { helperState = Helper.NONE })
    }

    private fun enter(cause: LifecycleCause) {
        inForeground = true
        lifecycle.foreground(cause)
    }

    private fun leave(cause: LifecycleCause) {
        inForeground = false
        lifecycle.background(cause)
    }

    private fun focusGoingToHelper() = when (helperState) {
        Helper.ACTIVE -> true

        // Its window has not reported yet; one that never takes focus stops counting after a while.
        Helper.STARTING -> nanoTime() - helperStartedAt < HELPER_FOCUS_WAIT_NANOS

        Helper.NONE, Helper.INACTIVE, Helper.CLOSING -> false
    }

    private fun helperStarted() {
        helperState = Helper.STARTING
        helperStartedAt = nanoTime()
    }

    private fun helperActive(active: Boolean) {
        if (active) {
            helperState = Helper.ACTIVE
            enter(LifecycleCause.HELPER_ACTIVE)
            return
        }
        val closing = helperState == Helper.CLOSING
        helperState = Helper.INACTIVE
        if (!ownFocused && !closing) leave(LifecycleCause.HELPER_INACTIVE)
    }

    private companion object {
        const val HELPER_FOCUS_WAIT_NANOS = 15_000_000_000L
    }
}
