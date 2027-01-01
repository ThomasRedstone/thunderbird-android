package net.thunderbird.app.ubuntutouch

import java.nio.file.Files
import java.nio.file.Path
import kotlin.concurrent.thread

/**
 * The process stood still for [seconds] and runs again. [kind] tells the two ways apart:
 * - [Kind.SUSPEND]: the whole phone slept (system suspend). CLOCK_MONOTONIC, which [System.nanoTime] reads, does not
 *   advance while the system is suspended; CLOCK_BOOTTIME (`/proc/uptime`) does.
 * - [Kind.FREEZE]: only this process was stopped (Lomiri's lifecycle pauses an unfocused app with SIGSTOP, then resumes
 *   it with SIGCONT). Both clocks advance, but nothing here ran.
 *
 * Neither comes with notice, so nothing can be finished beforehand: a suspend can come with the window still focused.
 */
internal data class ClockGap(val kind: Kind, val seconds: Long) {
    enum class Kind(val label: String) { SUSPEND("suspend"), FREEZE("freeze") }
}

/**
 * Finds [ClockGap]s from two clock readings a tick apart. [tickNanos] is how long the caller slept between readings;
 * a gap is reported once either clock ran at least [thresholdNanos] past that. The threshold is far above a garbage
 * collection pause or a busy phone's scheduling delay, so only a real stop is reported.
 */
internal class ClockGapDetector(private val tickNanos: Long, private val thresholdNanos: Long) {
    private var lastMonotonic = Long.MIN_VALUE
    private var lastBoot = Long.MIN_VALUE

    /** The readings now, both in nanoseconds; the result is the gap since the previous readings, if there was one. */
    fun sample(monotonicNanos: Long, bootNanos: Long): ClockGap? {
        val first = lastMonotonic == Long.MIN_VALUE
        val monotonic = monotonicNanos - lastMonotonic
        val boot = bootNanos - lastBoot
        lastMonotonic = monotonicNanos
        lastBoot = bootNanos
        if (first) return null
        val slept = boot - monotonic
        return when {
            slept >= thresholdNanos -> ClockGap(ClockGap.Kind.SUSPEND, boot / NANOS_PER_SECOND)
            monotonic - tickNanos >= thresholdNanos -> ClockGap(ClockGap.Kind.FREEZE, monotonic / NANOS_PER_SECOND)
            else -> null
        }
    }

    private companion object {
        const val NANOS_PER_SECOND = 1_000_000_000L
    }
}

/**
 * A daemon thread that reads both clocks every [TICK_MILLIS] and tells [lifecycle] of each [ClockGap]. While the
 * process is stopped the thread is stopped with it, so it costs nothing in the background; in the foreground it wakes
 * once every ten seconds to read two clocks.
 */
internal object SuspendWatch {
    private const val TICK_MILLIS = 10_000L
    private const val THRESHOLD_MILLIS = 30_000L
    private const val NANOS_PER_MILLI = 1_000_000L
    private val UPTIME: Path = Path.of("/proc/uptime")

    fun start(lifecycle: MailWindowLifecycle, onGap: (ClockGap) -> Unit = lifecycle::resumed) {
        val boot = ::bootNanos
        if (boot() == null) return // no /proc/uptime: not Linux, nothing to compare against
        val detector = ClockGapDetector(TICK_MILLIS * NANOS_PER_MILLI, THRESHOLD_MILLIS * NANOS_PER_MILLI)
        thread(isDaemon = true, name = "suspend-watch", priority = Thread.MIN_PRIORITY) {
            while (true) {
                val now = boot() ?: return@thread
                detector.sample(System.nanoTime(), now)?.let(onGap)
                Thread.sleep(TICK_MILLIS)
            }
        }
    }

    /** CLOCK_BOOTTIME from `/proc/uptime` (seconds with two decimals), or null where it cannot be read. */
    internal fun bootNanos(): Long? = runCatching {
        val seconds = Files.readString(UPTIME).substringBefore(' ').trim()
        (seconds.toBigDecimal() * 1_000_000_000L.toBigDecimal()).toLong()
    }.getOrNull()
}
