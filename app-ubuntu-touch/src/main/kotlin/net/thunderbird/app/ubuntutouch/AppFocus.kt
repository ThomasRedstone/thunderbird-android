package net.thunderbird.app.ubuntutouch

import java.awt.event.AWTEventListener
import java.awt.event.WindowEvent

/**
 * Tells [lifecycle] when the application as a whole gains or loses focus. Focus moving between windows of this
 * application (a dialog of our own) is not leaving it: nothing is saved or stopped, since the app will not be
 * suspended. It listens to every window, so that leaving for another app while a dialog has focus is still seen.
 */
internal fun appFocusListener(lifecycle: MailWindowLifecycle) = AWTEventListener { event ->
    if (event !is WindowEvent) return@AWTEventListener
    when (event.id) {
        WindowEvent.WINDOW_GAINED_FOCUS -> lifecycle.foreground()

        // AWT names the other window only when it is one of this application's.
        WindowEvent.WINDOW_LOST_FOCUS -> if (event.oppositeWindow == null) lifecycle.background()
    }
}
