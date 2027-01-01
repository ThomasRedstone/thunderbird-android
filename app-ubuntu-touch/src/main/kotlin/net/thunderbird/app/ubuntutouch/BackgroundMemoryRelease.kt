package net.thunderbird.app.ubuntutouch

import com.sun.management.HotSpotDiagnosticMXBean
import java.lang.management.ManagementFactory
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean
import javax.management.ObjectName
import kotlin.concurrent.thread

/**
 * Gives memory the app is not using back to the system when the window leaves the foreground, so that a phone short of
 * memory keeps it (and the app the user went to) alive.
 *
 * Lomiri suspends an app soon after it leaves the foreground, so nothing timed (a periodic collection, a trim interval)
 * would run there: this runs once, at once, off the UI thread. In order:
 * 1. a full collection with the heap free ratios lowered for its length, so the heap shrinks to what is live (with
 *    `-XX:-ShrinkHeapInSteps` from the launcher, in one collection rather than four), then the usual ratios again;
 * 2. Skia's font and resource caches, which refill as the window draws again;
 * 3. `malloc_trim`, which returns the C heap's free pages (Skia, AWT, the JVM's own) to the system.
 *
 * Nothing here touches mail data: an interrupted release only leaves memory that would have been freed. Returning to
 * the foreground before a step starts skips the remaining steps; the ratios are restored whatever happens.
 */
internal class BackgroundMemoryRelease(
    private val controls: MemoryControls = JvmMemoryControls,
    private val log: (String) -> Unit = System.err::println,
    private val diagnostics: SyncDiagnosticLog = SyncDiagnosticLog.None,
    private val start: (() -> Unit) -> Unit = { thread(isDaemon = true, name = "memory-release", block = it) },
) {
    private val running = AtomicBoolean(false)

    @Volatile private var foreground = true

    /** For [MailWindowLifecycle.watchForeground]. */
    fun onForeground(inForeground: Boolean) {
        foreground = inForeground
        if (!inForeground && running.compareAndSet(false, true)) {
            try {
                start {
                    try {
                        release()
                    } finally {
                        running.set(false)
                    }
                }
            } catch (@Suppress("TooGenericExceptionCaught") failure: Exception) {
                notStarted(failure)
            } catch (failure: OutOfMemoryError) {
                // No thread to be had: the release is skipped, and the next departure tries again.
                notStarted(failure)
            }
        }
    }

    private fun notStarted(failure: Throwable) {
        running.set(false)
        log("Mail: memory release not started: $failure")
    }

    private fun release() {
        val startedAt = System.nanoTime()
        val before = controls.residentBytes()
        val steps = listOf(
            "heap" to ::shrinkHeap,
            "render caches" to controls::purgeRenderCaches,
            "native heap" to controls::trimNativeHeap,
        )
        val done = steps.takeWhile { (name, step) ->
            if (foreground) return@takeWhile false
            try {
                step()
            } catch (@Suppress("TooGenericExceptionCaught") failure: Exception) {
                // Best effort: the next step is independent of this one.
                log("Mail: memory release, $name: $failure")
            }
            true
        }
        val after = controls.residentBytes()
        if (before != null && after != null) {
            val names = done.joinToString { it.first }
            log("Mail: background memory release ($names): resident ${before / MIB} -> ${after / MIB} MiB")
            diagnostics.memoryReleased(
                done.map { it.first.replace(' ', '-') },
                before / MIB,
                after / MIB,
                (System.nanoTime() - startedAt) / NANOS_PER_MILLI,
            )
        }
    }

    private fun shrinkHeap() {
        val min = controls.vmOption(MIN_FREE)
        val max = controls.vmOption(MAX_FREE)
        try {
            // Min first: HotSpot refuses a max below the current min, and a min above the current max.
            controls.setVmOption(MIN_FREE, "0")
            controls.setVmOption(MAX_FREE, SHRINK_MAX_FREE)
            controls.collect()
        } finally {
            runCatching { controls.setVmOption(MAX_FREE, max) }.onFailure { log("Mail: $MAX_FREE not restored: $it") }
            runCatching { controls.setVmOption(MIN_FREE, min) }.onFailure { log("Mail: $MIN_FREE not restored: $it") }
        }
    }

    internal companion object {
        const val MIN_FREE = "MinHeapFreeRatio"
        const val MAX_FREE = "MaxHeapFreeRatio"

        /** Leaves a tenth free after the collection, so the first allocations on return do not force a grow at once. */
        const val SHRINK_MAX_FREE = "10"
        private const val MIB = 1024 * 1024
        private const val NANOS_PER_MILLI = 1_000_000L
    }
}

/** What [BackgroundMemoryRelease] asks of the running JVM; a fake in tests. */
internal interface MemoryControls {
    fun vmOption(name: String): String
    fun setVmOption(name: String, value: String)
    fun collect()
    fun purgeRenderCaches()
    fun trimNativeHeap()

    /** The process's resident set, or null where it cannot be read. */
    fun residentBytes(): Long?
}

internal object JvmMemoryControls : MemoryControls {
    private val diagnostic by lazy { ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean::class.java) }

    override fun vmOption(name: String): String = diagnostic.getVMOption(name).value

    override fun setVmOption(name: String, value: String) = diagnostic.setVMOption(name, value)

    // The one place the app asks for a collection: the heap can only shrink in one, and the app is about to be idle.
    @Suppress("ExplicitGarbageCollectionCall")
    override fun collect() = System.gc()

    override fun purgeRenderCaches() = org.jetbrains.skia.Graphics.purgeAllCaches()

    /** jcmd's `System.trim_native_heap`, through the diagnostic-command bean (jcmd cannot attach under confinement). */
    override fun trimNativeHeap() {
        ManagementFactory.getPlatformMBeanServer().invoke(
            ObjectName("com.sun.management:type=DiagnosticCommand"),
            "systemTrimNativeHeap",
            arrayOf<Any>(arrayOf<String>()),
            arrayOf(Array<String>::class.java.name),
        )
    }

    /**
     * VmRSS from /proc/self/status. Not statm: the click's AppArmor profile allows a process its own `status` but not
     * its `statm`, so on the phone statm reads failed and every memory figure (and the release's log entry) was lost.
     */
    override fun residentBytes(): Long? = runCatching {
        residentBytesFromStatus(Files.readString(Path.of("/proc/self/status")))
    }.getOrNull()
}

private const val KIB = 1024L

/** The VmRSS line of a /proc/<pid>/status [text], in bytes; null when there is none. */
internal fun residentBytesFromStatus(text: String): Long? = text.lineSequence()
    .firstOrNull { it.startsWith("VmRSS:") }
    ?.removePrefix("VmRSS:")
    ?.trim()
    ?.removeSuffix("kB")
    ?.trim()
    ?.toLongOrNull()
    ?.times(KIB)
