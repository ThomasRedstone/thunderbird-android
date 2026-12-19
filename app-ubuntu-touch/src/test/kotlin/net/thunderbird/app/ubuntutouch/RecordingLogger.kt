package net.thunderbird.app.ubuntutouch

import net.thunderbird.components.core.logging.DefaultLogger
import net.thunderbird.components.core.logging.LogEvent
import net.thunderbird.components.core.logging.LogLevel
import net.thunderbird.components.core.logging.LogSink

/**
 * Collects what Thunderbird's engine logs so a test can prove no secret or mail text reached it. The shared engine
 * logs ordinary progress, so the check is on the content, not on logging as such.
 */
class RecordingLogger {
    private val lines = java.util.concurrent.CopyOnWriteArrayList<String>()

    val logger = DefaultLogger(
        object : LogSink {
            override val level = LogLevel.VERBOSE
            override fun log(event: LogEvent) {
                lines += event.message
            }
        },
    )

    fun dump() = lines.joinToString(" | ")

    fun assertNoneContain(vararg secrets: String) {
        val leaked = lines.filter { line -> secrets.any { line.contains(it) } }
        check(leaked.isEmpty()) { "Log leaked protected text: $leaked" }
    }
}
