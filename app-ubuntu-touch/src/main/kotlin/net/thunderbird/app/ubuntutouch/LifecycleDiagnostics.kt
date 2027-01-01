package net.thunderbird.app.ubuntutouch

import java.lang.management.ManagementFactory
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import net.thunderbird.app.ubuntutouch.DiagnosticEntries.MIB
import net.thunderbird.app.ubuntutouch.DiagnosticEntries.alive

/**
 * Records the window's lifecycle in the sync diagnostic log, the file the sync engine writes, so that what the phone
 * really sends the app on an app switch or screen off can be read back afterwards: each foreground and background
 * entry names the signal that caused it ([LifecycleCause]) and the resident memory at that moment; the memory release
 * adds its own entry with the memory before and after it; a resume after a suspend or freeze has its own entry. Like
 * the rest of the file it records no content: no address, subject, folder or account name.
 *
 * An `alive` entry every [ALIVE_MINUTES] minutes while the process runs ([startAlive]) shows, on a later reading,
 * when it stopped: the entries stop when the process is frozen (and a `resumed` entry follows if it runs again),
 * killed, or exits (after an `exit` entry).
 *
 * Entries are written on [io], not on the AWT thread that reports the change: the file is written with SYNC.
 */
internal class LifecycleDiagnostics(
    private val log: SyncDiagnosticLog,
    private val residentBytes: () -> Long? = JvmMemoryControls::residentBytes,
    private val heapUsedBytes: () -> Long = { Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() } },
    private val upMillis: () -> Long = { ManagementFactory.getRuntimeMXBean().uptime },
    private val io: Executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "lifecycle-log").apply { isDaemon = true }
    },
) {
    @Volatile private var inForeground = true

    fun attach(lifecycle: MailWindowLifecycle) {
        lifecycle.watchTransitions(::transition)
        lifecycle.watchResume(::resumed)
    }

    fun transition(foreground: Boolean, cause: LifecycleCause) {
        inForeground = foreground
        val resident = residentBytes()?.div(MIB)
        io.execute { log.transition(foreground, cause, resident) }
    }

    fun resumed(gap: ClockGap) {
        val foreground = inForeground
        io.execute { log.resumed(gap, foreground) }
    }

    /** Writes an `alive` entry: resident memory, heap in use, whether the window is in the foreground, uptime. */
    fun alive() {
        log.alive(residentBytes()?.div(MIB), heapUsedBytes() / MIB, inForeground, upMillis() / MILLIS_PER_SECOND)
    }

    /** A daemon thread that writes [alive] now and every [ALIVE_MINUTES] minutes; a frozen process writes none. */
    fun startAlive() {
        thread(isDaemon = true, name = "alive-log", priority = Thread.MIN_PRIORITY) {
            while (true) {
                alive()
                Thread.sleep(ALIVE_MINUTES * MILLIS_PER_MINUTE)
            }
        }
    }

    internal companion object {
        /** Often enough to place a stop within a mail check interval (fifteen minutes at the shortest). */
        const val ALIVE_MINUTES = 5L
        private const val MILLIS_PER_MINUTE = 60_000L
        private const val MILLIS_PER_SECOND = 1000L
    }
}
