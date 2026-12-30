package net.thunderbird.app.ubuntutouch

import java.nio.file.Path

/** Child JVM for [ClassDataArchiveTest]: `dump <target>` dumps now; `later` dumps as the launcher asks; `run` exits. */
object ClassDataDumpMain {
    private const val WAIT_MS = 30_000L

    @JvmStatic
    fun main(args: Array<String>) {
        when (args[0]) {
            "dump" -> println("DUMPED ${ClassDataArchive.dump(Path.of(args[1]))}")

            "later" -> {
                ClassDataArchive.dumpLaterIfRequested(settleMillis = 0)
                println("STARTED")
                Thread.sleep(WAIT_MS)
            }

            else -> println("RAN")
        }
    }
}
