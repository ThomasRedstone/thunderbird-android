package net.thunderbird.app.ubuntutouch

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * A small on-disk record of what the sync engine did, so a sync that failed or never finished can be explained
 * later: when each step started and ended, how many messages the folder held before and after, and the class of
 * any error. It never records message content, addresses, folder names other than the Inbox, server names or
 * credentials. A step with a start line and no end line stopped without unwinding (the process died).
 *
 * The file is kept below [MAX_BYTES]; the previous one is kept beside it with a `.1` suffix.
 */
internal class SyncDiagnosticLog(private val file: Path?) {
    /** The sync engine was built: once per app start, before its first sync. */
    fun engineStarted(version: String) = write("engine-start version=$version")

    fun stepStarted(step: String, folder: String? = null, localCount: Int? = null) =
        write(line("start", step, folder, "local" to localCount))

    fun stepFinished(step: String, startedAt: Long, folder: String? = null, localCount: Int? = null) =
        write(line("end", step, folder, "local" to localCount, "ms" to System.currentTimeMillis() - startedAt))

    fun stepFailed(
        step: String,
        startedAt: Long,
        failure: Throwable,
        folder: String? = null,
        localCount: Int? = null,
    ) = write(
        line(
            "fail",
            step,
            folder,
            "local" to localCount,
            "ms" to System.currentTimeMillis() - startedAt,
        ) + " error=${failure.classChain()}",
    )

    /**
     * The window came to the foreground ([foreground] true) or left it, because of [cause]; [residentMib] is the
     * process's resident memory then (before any release, on leaving).
     */
    fun transition(foreground: Boolean, cause: LifecycleCause, residentMib: Long?) = write(
        listOfNotNull(
            if (foreground) "foreground" else "background",
            "cause=${cause.label}",
            residentMib?.let { "rss=${it}MiB" },
        ).joinToString(" "),
    )

    /**
     * The background memory release ran [steps] (fewer than all when the window returned first), taking the resident
     * memory from [beforeMib] to [afterMib]. Its time against the `background` entry's shows whether Lomiri froze the
     * process before it finished.
     */
    fun memoryReleased(steps: List<String>, beforeMib: Long, afterMib: Long, millis: Long) = write(
        "background-release steps=${steps.joinToString(",").ifEmpty { "none" }} " +
            "rss-before=${beforeMib}MiB rss-after=${afterMib}MiB ms=$millis",
    )

    /** The process ran again after [gap]; [inForeground] is whether its window still counted as in the foreground. */
    fun resumed(gap: ClockGap, inForeground: Boolean) =
        write("resumed after=${gap.kind.label} secs=${gap.seconds} foreground=$inForeground")

    /**
     * An entry of [event] and its [fields] (those with a null value left out), for the entries [DiagnosticEntries]
     * builds. Callers pass only counts, durations, labels of their own and class names: never content.
     */
    fun record(event: String, vararg fields: Pair<String, Any?>) =
        write((listOf(event) + fields.mapNotNull { (key, value) -> value?.let { "$key=$it" } }).joinToString(" "))

    private fun line(event: String, step: String, folder: String?, vararg counts: Pair<String, Any?>): String {
        val parts = mutableListOf(event, "step=$step")
        folder?.let { parts += "folder=${folderLabel(it)}" }
        counts.forEach { (key, value) -> if (value != null) parts += "$key=$value" }
        return parts.joinToString(" ")
    }

    @Synchronized
    private fun write(entry: String) {
        val target = file ?: return
        try {
            if (Files.exists(target) && Files.size(target) > MAX_BYTES) {
                Files.move(target, target.resolveSibling("${target.fileName}.1"), StandardCopyOption.REPLACE_EXISTING)
            }
            val stamp = Instant.now().truncatedTo(ChronoUnit.MILLIS)
            Files.writeString(
                target,
                "$stamp $entry\n",
                StandardOpenOption.CREATE,
                StandardOpenOption.APPEND,
                StandardOpenOption.WRITE,
                StandardOpenOption.SYNC,
            )
        } catch (@Suppress("SwallowedException") ignored: IOException) {
            // A diagnostic that cannot be written never stops a sync.
        }
    }

    companion object {
        private const val MAX_BYTES = 256 * 1024L
        private const val MAX_CAUSES = 4

        /** Records nothing. */
        val None = SyncDiagnosticLog(null)

        /** Only the Inbox is named; any other folder's name may be personal. */
        internal fun folderLabel(serverId: String): String =
            if (serverId.equals("INBOX", ignoreCase = true)) "inbox" else "other"

        /**
         * The error's class and its causes' classes, never their messages (they can name servers or accounts). A cause
         * of the same class as the error it caused is left out: kotlinx.coroutines' stack-trace recovery wraps an
         * exception in a copy of itself when it crosses a dispatcher.
         */
        internal fun Throwable.classChain(): String = generateSequence(this) {
            it.cause?.takeIf { cause -> cause !== it }
        }
            .take(MAX_CAUSES * 2)
            .map { it.javaClass.simpleName.ifEmpty { it.javaClass.name } }
            .fold(emptyList<String>()) { chain, name -> if (chain.lastOrNull() == name) chain else chain + name }
            .take(MAX_CAUSES)
            .joinToString("<")
    }
}
