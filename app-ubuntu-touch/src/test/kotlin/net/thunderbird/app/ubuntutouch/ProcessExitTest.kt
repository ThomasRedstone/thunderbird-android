package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isTrue
import assertk.assertions.matches
import java.nio.file.Files
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProcessExitTest {
    @get:Rule
    val directory = TemporaryFolder()

    private val file by lazy { directory.root.toPath().resolve("sync-diagnostics.log") }

    private fun entries() = Files.readAllLines(file).map { it.substringAfter(' ') }

    @Test
    fun `the exit entry names the cause noted last, with resident memory and uptime`() {
        val testSubject = ProcessExit(SyncDiagnosticLog(file)) { 412L * 1024 * 1024 }
        testSubject.write(upMillis = 1_500)
        testSubject.windowClosed()
        testSubject.write(upMillis = 6_537_000)

        assertThat(entries()).containsExactly(
            "exit cause=exit rss=412MiB up=1s",
            "exit cause=window-closed rss=412MiB up=6537s",
        )
    }

    @Test
    fun `SIGTERM is noted before the JVM's own handler shuts down, and the hook writes it`() {
        ChildJvm.start(ProcessExitMain::class.java.name, listOf("wait", file.toString())).use { child ->
            child.awaitLine("READY")
            assertThat(child.terminate()).isTrue()
            assertThat(child.process.exitValue() == SIGTERM_EXIT).isTrue()
        }
        assertThat(entries().single()).matches(Regex("exit cause=sigterm rss=\\d+MiB up=\\d+s"))
    }

    @Test
    fun `a main that returns is an exit with no cause noted`() {
        ChildJvm.start(ProcessExitMain::class.java.name, listOf("return", file.toString())).use { child ->
            child.awaitLine("READY")
            assertThat(child.process.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)).isTrue()
        }
        assertThat(entries().single()).matches(Regex("exit cause=exit rss=\\d+MiB up=\\d+s"))
    }

    private companion object {
        /** 128 + 15: the JVM's own SIGTERM handler ran, so the note handed the signal on. */
        const val SIGTERM_EXIT = 143
    }
}
