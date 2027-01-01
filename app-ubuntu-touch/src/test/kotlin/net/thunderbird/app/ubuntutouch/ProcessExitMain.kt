package net.thunderbird.app.ubuntutouch

import java.nio.file.Path
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/** Child JVM for [ProcessExitTest]: `wait <log>` waits to be signalled; `return <log>` returns from main. */
object ProcessExitMain {
    private const val WAIT_MS = 30_000L

    @JvmStatic
    fun main(args: Array<String>) {
        val exit = ProcessExit(SyncDiagnosticLog(Path.of(args[1])))
        exit.installSignalNotes()
        AppShutdown(MailWindowLifecycle(CoroutineScope(Dispatchers.Default)), {}, null, beforeSaves = { exit.write() })
            .install()
        println("READY")
        if (args[0] == "wait") Thread.sleep(WAIT_MS)
    }
}
