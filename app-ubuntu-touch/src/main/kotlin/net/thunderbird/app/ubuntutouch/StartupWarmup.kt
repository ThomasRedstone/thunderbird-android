package net.thunderbird.app.ubuntutouch

import java.awt.Toolkit
import java.util.concurrent.CompletableFuture
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.koin.core.Koin

/**
 * Work that the first window needs but that can run beside the rest of start-up, on the cores the phone has spare:
 * the AWT toolkit and Skia's font manager (both slow to initialise on first use), and the bundled feature flags.
 */
internal object StartupWarmup {
    /** Starts the AWT toolkit and reads the screen size from it; the result is awaited when the window is sized. */
    fun screenSize(): CompletableFuture<java.awt.Dimension> {
        val size = CompletableFuture<java.awt.Dimension>()
        thread(isDaemon = true, name = "awt-warmup") {
            try {
                size.complete(Toolkit.getDefaultToolkit().screenSize)
            } catch (@Suppress("TooGenericExceptionCaught") failure: Throwable) {
                size.completeExceptionally(failure)
            }
        }
        return size
    }

    /** Loads Skia's native library and system fonts, which Compose would otherwise do while creating the window. */
    fun skia() {
        thread(isDaemon = true, name = "skia-warmup") {
            try {
                org.jetbrains.skia.FontMgr.default
            } catch (@Suppress("TooGenericExceptionCaught", "SwallowedException") ignored: Throwable) {
                // Compose initialises it again, with the same failure, when it needs it.
            }
        }
    }

    /**
     * Loads the bundled feature-flag catalog on its own thread. The result completes once the flags can be read, and
     * stays failed-silent: [initializeBundledFeatureFlags] already gives up after its own timeout.
     */
    fun featureFlags(koin: Koin): CompletableFuture<Unit> {
        val ready = CompletableFuture<Unit>()
        thread(isDaemon = true, name = "feature-flags") {
            try {
                runBlocking { initializeBundledFeatureFlags(koin) }
            } finally {
                ready.complete(Unit)
            }
        }
        return ready
    }
}
