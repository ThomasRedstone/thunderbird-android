package net.thunderbird.app.ubuntutouch

import java.lang.management.ManagementFactory
import net.thunderbird.app.ubuntutouch.DiagnosticEntries.MIB
import net.thunderbird.app.ubuntutouch.DiagnosticEntries.exited
import sun.misc.Signal
import sun.misc.SignalHandler

/**
 * Notes why the process is exiting, so that the shutdown hook can write an `exit` entry with the cause. The JVM
 * runs the same shutdown hooks however it exits, so the cause is noted on the way in: [windowClosed] by the window's
 * close, and a signal by a handler that notes it and then hands the signal on to the JVM's own, which starts the
 * shutdown as before. SIGKILL cannot be handled; a process killed with it writes no entry.
 */
internal class ProcessExit(
    private val log: SyncDiagnosticLog,
    private val residentBytes: () -> Long? = JvmMemoryControls::residentBytes,
) {
    @Volatile var cause: ExitCause = ExitCause.EXIT
        private set

    fun windowClosed() {
        cause = ExitCause.WINDOW_CLOSED
    }

    /** Notes [signal] as the cause: the handler installed for it calls this before the JVM's own. */
    fun signalled(signal: ExitCause) {
        cause = signal
    }

    /** Writes the `exit` entry; the first thing the shutdown hook does, while the stores are still open. */
    fun write(upMillis: Long = ManagementFactory.getRuntimeMXBean().uptime) {
        log.exited(cause, residentBytes()?.div(MIB), upMillis / MILLIS_PER_SECOND)
    }

    /**
     * Chains a noting handler in front of the JVM's for SIGTERM (lomiri-app-launch stopping the app, an install's
     * stop-running.sh, the session ending), SIGINT and SIGHUP. A signal the JVM keeps for itself (with -Xrs, say)
     * is left alone, and so is one with no Java handler before ours (ignored, as under nohup, or the default): the
     * note would have nothing to hand the signal on to.
     */
    fun installSignalNotes() {
        SIGNALS.forEach { (name, cause) ->
            try {
                var previous: SignalHandler = SignalHandler.SIG_DFL
                previous = Signal.handle(Signal(name)) { signal ->
                    signalled(cause)
                    previous.handle(signal)
                }
                if (previous == SignalHandler.SIG_DFL || previous == SignalHandler.SIG_IGN) {
                    Signal.handle(Signal(name), previous)
                }
            } catch (@Suppress("SwallowedException") refused: IllegalArgumentException) {
                // the JVM will not let this signal be handled here; its exit is then noted as EXIT
            }
        }
    }

    private companion object {
        const val MILLIS_PER_SECOND = 1000L
        val SIGNALS = listOf("TERM" to ExitCause.SIGTERM, "INT" to ExitCause.SIGINT, "HUP" to ExitCause.SIGHUP)
    }
}
