package net.thunderbird.app.ubuntutouch

import java.lang.management.ManagementFactory
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import javax.management.ObjectName
import kotlin.concurrent.thread

/**
 * Writes the class data sharing archive from inside the running app, once it has settled.
 *
 * The launcher asks for this (by setting [DUMP_TO]) on the first run after an install, when the archive for the
 * installed version is missing or older than the app. Once it is written, archives of other versions are deleted: each
 * is tens of megabytes, and the launcher cannot delete them (confinement runs no host commands). jcmd cannot dump on
 * the phone: attaching needs a file in the app's working directory or in /tmp, and click confinement denies both. The
 * JVM's diagnostic-command bean runs the same command in-process.
 */
internal object ClassDataArchive {
    const val DUMP_TO = "MAIL_CDS_DUMP_TO"
    private const val SETTLE_MILLIS = 45_000L
    private const val ARCHIVE_PREFIX = "mail-demo"
    private const val MIB = 1024 * 1024

    /** Starts the delayed dump when the launcher asked for one; otherwise does nothing. */
    fun dumpLaterIfRequested(
        environment: (String) -> String? = System::getenv,
        settleMillis: Long = SETTLE_MILLIS,
        log: (String) -> Unit = System.err::println,
        controls: MemoryControls = JvmMemoryControls,
    ) {
        val target = environment(DUMP_TO)?.takeIf { it.isNotBlank() }?.let(Path::of) ?: return
        thread(isDaemon = true, name = "cds-dump", priority = Thread.MIN_PRIORITY) {
            Thread.sleep(settleMillis)
            dump(target, log)
            releaseAfterDump(controls, log)
        }
    }

    /**
     * Hands back the native memory the dump used. HotSpot builds the archive in malloc'd memory (tables of every class
     * and symbol it copies) and frees it afterwards, but glibc keeps freed memory mapped: on the PC with the phone's
     * options, about 100 MiB that stayed resident until the window next left the foreground, which on the phone is
     * after the first two minutes of the first run after an install. Run whether or not the dump succeeded: a
     * failed one may have built most of its tables.
     */
    internal fun releaseAfterDump(controls: MemoryControls, log: (String) -> Unit) {
        val before = controls.residentBytes()
        try {
            controls.trimNativeHeap()
        } catch (@Suppress("TooGenericExceptionCaught") failure: Exception) {
            log("Mail: native heap not trimmed after the archive dump: $failure")
            return
        }
        val after = controls.residentBytes()
        if (before != null && after != null) {
            log("Mail: native heap trimmed after the archive dump: resident ${before / MIB} -> ${after / MIB} MiB")
        }
    }

    /** Dumps to a temporary file beside [target] and renames it, so a half-written archive is never mapped. */
    fun dump(target: Path, log: (String) -> Unit = System.err::println): Boolean {
        val pending = target.resolveSibling("${target.fileName}.${ProcessHandle.current().pid()}.new")
        return try {
            Files.deleteIfExists(pending)
            ManagementFactory.getPlatformMBeanServer().invoke(
                ObjectName("com.sun.management:type=DiagnosticCommand"),
                "vmCds",
                arrayOf<Any>(arrayOf("dynamic_dump", pending.toString())),
                arrayOf(Array<String>::class.java.name),
            )
            check(Files.size(pending) > 0) { "the JVM wrote no archive" }
            Files.move(pending, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            // Best effort: the archive is in place whether or not the old ones go.
            runCatching { removeOtherArchives(target) }
            true
        } catch (@Suppress("TooGenericExceptionCaught") failure: Exception) {
            // The app runs on without the archive; the next start asks again.
            log("Mail: class data archive not written: $failure")
            runCatching { Files.deleteIfExists(pending) }
            false
        }
    }

    /** Deletes older versions' archives and dumps a killed run left half-written; other files in the cache stay. */
    private fun removeOtherArchives(target: Path) {
        Files.newDirectoryStream(target.toAbsolutePath().parent).use { entries ->
            entries.filter { it.fileName != target.fileName && isArchive(it.fileName.toString()) }
                .forEach { stale -> runCatching { Files.delete(stale) } }
        }
    }

    private fun isArchive(name: String) =
        name.startsWith(ARCHIVE_PREFIX) && (name.endsWith(".jsa") || (name.contains(".jsa.") && name.endsWith(".new")))
}
