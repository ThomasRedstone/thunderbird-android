package net.thunderbird.app.ubuntutouch

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Loads the classes that the app's screens load the first time they open (Settings, an account's settings, the server
 * settings page, the composer, search, the reader, the move picker), on a background thread once start-up has settled.
 *
 * Compose loads a screen's classes on the UI thread as it first composes it, each read from the app's jars. With those
 * jar pages out of the page cache and the disk busy, every class waits on the disk and the first open froze the window
 * for 2 to 8 seconds on the PC (jcmd: the UI thread in `RandomAccessFile.readBytes0` under `BuiltinClassLoader`); the
 * phone's storage is slower. Classes are only loaded here, not initialised: no screen code runs, and the UI thread
 * later finds them defined and reads nothing.
 *
 * The list is [CLASS_LIST], kept by `scripts/first-open-classes.sh` from the class-load log of each first open; a test
 * fails when a listed class no longer exists. A class missing at run time is counted and skipped.
 *
 * It waits for [idle] (the first message list shown with the start-up sync over) or [FALLBACK_MILLIS], whichever comes
 * first, then [SETTLE_MILLIS]. It does nothing when the system has less than [MIN_AVAILABLE_BYTES] available
 * (`MemAvailable`), where the memory the classes take is worth more than a faster first open. On the first run after an
 * install it usually runs before the class data archive is dumped ([ClassDataArchive], 45 s in), so the archive holds
 * these classes too.
 *
 * A second instance loads [SETUP_CLASS_LIST] when the app shows it has no account; see Main.kt.
 */
internal class FirstOpenWarmup(
    private val classNames: () -> List<String> = ::listedClasses,
    private val availableBytes: () -> Long? = { readMemAvailable(Path.of("/proc/meminfo")) },
    private val load: (String) -> Unit = { Class.forName(it, false, FirstOpenWarmup::class.java.classLoader) },
    private val log: (String) -> Unit = System.err::println,
    private val minimumAvailable: Long = MIN_AVAILABLE_BYTES,
    /** Names the list in the log lines. */
    private val what: String = "first-open",
) {
    private val idleSeen = CountDownLatch(1)
    private val started = AtomicBoolean(false)

    /** Start-up has settled: the first message list shows and no sync is running. Safe to call repeatedly. */
    fun idle() = idleSeen.countDown()

    /**
     * Starts the background thread (once). It waits as described on the class, then [warm]s; the returned future
     * completes with what it did.
     */
    fun start(
        fallbackMillis: Long = FALLBACK_MILLIS,
        settleMillis: Long = SETTLE_MILLIS,
        startThread: (() -> Unit) -> Unit = {
            thread(isDaemon = true, name = "first-open-warmup", priority = Thread.MIN_PRIORITY, block = it)
        },
    ): CompletableFuture<Outcome> {
        val outcome = CompletableFuture<Outcome>()
        if (!started.compareAndSet(false, true)) return outcome.apply { complete(Outcome.AlreadyStarted) }
        startThread {
            try {
                idleSeen.await(fallbackMillis, TimeUnit.MILLISECONDS)
                Thread.sleep(settleMillis)
                outcome.complete(warm())
            } catch (@Suppress("TooGenericExceptionCaught") failure: Throwable) {
                outcome.completeExceptionally(failure)
            }
        }
        return outcome
    }

    /** Loads every listed class now, unless memory is short. */
    fun warm(): Outcome {
        val available = availableBytes()
        if (available != null && available < minimumAvailable) {
            val below = "below ${minimumAvailable / MIB}"
            log("Mail: $what classes not loaded: ${available / MIB} MiB available, $below")
            return Outcome.Skipped(available)
        }
        val began = System.nanoTime()
        var loaded = 0
        var missing = 0
        for (name in classNames()) {
            try {
                load(name)
                loaded++
            } catch (@Suppress("SwallowedException") gone: ClassNotFoundException) {
                missing++
            } catch (@Suppress("SwallowedException") gone: LinkageError) {
                missing++
            }
        }
        val millis = (System.nanoTime() - began) / NANOS_PER_MILLI
        log("Mail: $what classes loaded: $loaded in $millis ms ($missing missing)")
        return Outcome.Warmed(loaded, missing)
    }

    sealed interface Outcome {
        data class Warmed(val loaded: Int, val missing: Int) : Outcome
        data class Skipped(val availableBytes: Long) : Outcome
        data object AlreadyStarted : Outcome
    }

    companion object {
        /** On the classpath beside this class: one binary class name a line; `#` starts a comment. */
        const val CLASS_LIST = "first-open-classes.txt"

        /**
         * The account setup wizard's classes, in the same form. The wizard opens once per account, so these are
         * loaded only while there is no account (the welcome page, or the Mailboxes page offering "Set up account").
         */
        const val SETUP_CLASS_LIST = "account-setup-classes.txt"

        /**
         * The FP4 has about 3 GB available in normal use, and its low-memory guard starts closing background apps
         * below 1200 MB. Loading the list costs about 9 MB of metaspace and 15 to 35 MB of resident memory (measured on
         * the PC, 1650 classes); below 1 GiB that is better left free, and a first open may then pause as before.
         */
        const val MIN_AVAILABLE_BYTES = 1024L * 1024 * 1024
        const val FALLBACK_MILLIS = 60_000L
        const val SETTLE_MILLIS = 5_000L
        private const val MIB = 1024 * 1024
        private const val NANOS_PER_MILLI = 1_000_000

        /** The class names in [list] ([CLASS_LIST] by default), in order, without comments, blank lines or repeats. */
        fun listedClasses(list: String = CLASS_LIST): List<String> =
            FirstOpenWarmup::class.java.getResourceAsStream(list)?.bufferedReader()?.use { reader ->
                parseClassList(reader.readLines())
            }.orEmpty()

        fun parseClassList(lines: List<String>): List<String> =
            lines.map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }.distinct()

        /** `MemAvailable` from a `/proc/meminfo` file, in bytes; null when it cannot be read. */
        fun readMemAvailable(meminfo: Path): Long? = try {
            parseMemAvailable(Files.readAllLines(meminfo))
        } catch (@Suppress("SwallowedException") unreadable: IOException) {
            null
        }

        fun parseMemAvailable(lines: List<String>): Long? = lines.firstOrNull { it.startsWith("MemAvailable:") }
            ?.removePrefix("MemAvailable:")?.trim()?.split(Regex("\\s+"))
            ?.takeIf { it.size == 2 && it[1] == "kB" }
            ?.get(0)?.toLongOrNull()?.times(KIB)

        private const val KIB = 1024L
    }
}
