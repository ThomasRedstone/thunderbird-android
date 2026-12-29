package net.thunderbird.app.ubuntutouch

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/**
 * Start-up timeline for measuring launches: each [mark] appends one line `<epoch-ms> <name>` to [target], once per
 * name. With no target a mark costs one field read. It records milestones only, never content.
 */
internal class StartupTimeline(private val target: Path?) {
    private val seen = HashSet<String>()

    /** Records [name] the first time it is reached; later calls with the same name do nothing. */
    fun mark(name: String) {
        val file = target ?: return
        synchronized(seen) {
            if (!seen.add(name)) return
            try {
                Files.writeString(
                    file,
                    "${System.currentTimeMillis()} $name\n",
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND,
                )
            } catch (@Suppress("SwallowedException") ignored: IOException) {
                // A trace that cannot be written never stops the app.
            }
        }
    }
}

/** The process-wide timeline; opt-in: `MAIL_STARTUP_TRACE` names the file to write. */
internal object StartupTrace {
    private val timeline = StartupTimeline(
        System.getenv("MAIL_STARTUP_TRACE")?.takeIf { it.isNotBlank() }?.let(Path::of),
    )

    fun mark(name: String) = timeline.mark(name)
}
