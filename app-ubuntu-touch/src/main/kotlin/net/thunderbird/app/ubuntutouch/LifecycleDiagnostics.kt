package net.thunderbird.app.ubuntutouch

import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Records the window's lifecycle in the sync diagnostic log, the file the sync engine writes, so that what the phone
 * really sends the app on an app switch or screen off can be read back afterwards: each foreground and background
 * entry names the signal that caused it ([LifecycleCause]) and the resident memory at that moment; the memory release
 * adds its own entry with the memory before and after it; a resume after a suspend or freeze has its own entry. Like
 * the rest of the file it records no content: no address, subject, folder or account name.
 *
 * Entries are written on [io], not on the AWT thread that reports the change: the file is written with SYNC.
 */
internal class LifecycleDiagnostics(
    private val log: SyncDiagnosticLog,
    private val residentBytes: () -> Long? = JvmMemoryControls::residentBytes,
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

    private companion object {
        const val MIB = 1024L * 1024L
    }
}
