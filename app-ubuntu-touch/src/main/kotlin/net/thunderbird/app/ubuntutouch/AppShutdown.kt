package net.thunderbird.app.ubuntutouch

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** How long the shutdown hook waits for open editors to save; stop-running.sh waits 20 s for the whole exit. */
internal const val SHUTDOWN_SAVE_TIMEOUT_MS = 10_000L

/**
 * What the process does on its way out, however it was asked to stop: SIGTERM (an install's stop-running.sh, the
 * session ending), SIGINT, or the last window closing. [beforeSaves] runs first (the diagnostic log's exit entry).
 * Open editors save as on a window close (the composer writes its text as a draft), then the stores close, then the
 * data-directory lock is released. A JVM shutdown hook runs it; kill -9 runs nothing, and then the kernel still
 * releases the lock.
 */
internal class AppShutdown(
    private val lifecycle: MailWindowLifecycle,
    private val closeStores: () -> Unit,
    private val lock: AutoCloseable?,
    private val log: (String) -> Unit = System.err::println,
    private val saveTimeoutMs: Long = SHUTDOWN_SAVE_TIMEOUT_MS,
    private val beforeSaves: () -> Unit = {},
) {
    @Suppress("TooGenericExceptionCaught") // Each step runs whatever the one before it did.
    fun run() {
        try {
            beforeSaves()
        } catch (failure: Exception) {
            log("Shutdown: the exit entry was not written: ${failure.javaClass.simpleName}")
        }
        // The saves run on the UI dispatcher; awaiting them here is cancellable, so a stuck UI thread costs only the
        // timeout, never the rest of the shutdown.
        val saves = lifecycle.saveAllAsync()
        val result = try {
            runBlocking { withTimeoutOrNull(saveTimeoutMs) { saves.await() } }
        } catch (failure: Exception) {
            log("Shutdown: saving open editors failed: ${failure.javaClass.simpleName}")
            null
        }
        if (result == null) {
            saves.cancel()
            log("Shutdown: open editors not saved within $saveTimeoutMs ms")
        } else {
            log("Shutdown: saved ${result.first} of ${result.second} open editor(s)")
        }
        try {
            closeStores()
            log("Shutdown: stores closed")
        } catch (failure: Exception) {
            log("Shutdown: closing the stores failed: ${failure.javaClass.simpleName}")
        }
        try {
            lock?.close()
        } catch (failure: Exception) {
            log("Shutdown: releasing the instance lock failed: ${failure.javaClass.simpleName}")
        }
    }

    /** Registers [run] as a JVM shutdown hook. */
    fun install() {
        Runtime.getRuntime().addShutdownHook(Thread(::run, "mail-shutdown"))
    }
}
