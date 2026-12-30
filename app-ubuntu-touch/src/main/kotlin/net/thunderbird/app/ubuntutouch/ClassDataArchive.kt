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
 * The launcher asks for this (by setting [DUMP_TO]) on the first run after an install, when the archive is missing
 * or older than the app. jcmd cannot do it on the phone: attaching needs a file in the app's working directory or in
 * /tmp, and click confinement denies both. The JVM's diagnostic-command bean runs the same command in-process.
 */
internal object ClassDataArchive {
    const val DUMP_TO = "MAIL_CDS_DUMP_TO"
    private const val SETTLE_MILLIS = 45_000L

    /** Starts the delayed dump when the launcher asked for one; otherwise does nothing. */
    fun dumpLaterIfRequested(
        environment: (String) -> String? = System::getenv,
        settleMillis: Long = SETTLE_MILLIS,
        log: (String) -> Unit = System.err::println,
    ) {
        val target = environment(DUMP_TO)?.takeIf { it.isNotBlank() }?.let(Path::of) ?: return
        thread(isDaemon = true, name = "cds-dump", priority = Thread.MIN_PRIORITY) {
            Thread.sleep(settleMillis)
            dump(target, log)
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
            true
        } catch (@Suppress("TooGenericExceptionCaught") failure: Exception) {
            // The app runs on without the archive; the next start asks again.
            log("Mail: class data archive not written: $failure")
            runCatching { Files.deleteIfExists(pending) }
            false
        }
    }
}
