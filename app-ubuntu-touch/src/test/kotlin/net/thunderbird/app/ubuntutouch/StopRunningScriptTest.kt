package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isTrue
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * packaging/stop-running.sh against real processes on this PC: HOME and XDG_DATA_HOME point at a temporary
 * directory, and MAIL_TEST_MODE=1 moves the click directory into it. The script itself only reads and signals.
 */
class StopRunningScriptTest {
    @get:Rule val directory = TemporaryFolder()

    private val script = Path.of("packaging/stop-running.sh").toAbsolutePath()
    private val home by lazy { directory.newFolder("home") }
    private val dataHome by lazy { directory.newFolder("data") }
    private val clickRoot by lazy { directory.newFolder("click") }
    private val dataDirectory by lazy { dataHome.resolve(APP_DATA_DIRECTORY).apply { mkdirs() } }
    private val holderMain = InstanceHolderMain::class.java.name

    @Test
    fun `nothing to stop when the app has never run`() {
        val testSubject = runScript()

        assertThat(testSubject.exitCode).isEqualTo(0)
        assertThat(testSubject.output).contains("not running (no ")
    }

    @Test
    fun `a stale pid in a free lock file is not signalled`() {
        val bystander = ProcessBuilder("sleep", "60").start()
        try {
            dataDirectory.resolve(INSTANCE_LOCK_FILE).writeText("pid=${bystander.pid()}\n")

            val testSubject = runScript()

            assertThat(testSubject.exitCode).isEqualTo(0)
            assertThat(testSubject.output).contains("the lock is free")
            assertThat(bystander.isAlive).isTrue()
        } finally {
            bystander.destroyForcibly()
        }
    }

    @Test
    fun `a lock holder that is not the app's java from the click directory is refused`() {
        ChildJvm.start(holderMain, listOf(dataDirectory.path)).use { holder ->
            holder.awaitLine("READY")

            val testSubject = runScript()

            assertThat(testSubject.exitCode).isEqualTo(2)
            assertThat(
                testSubject.output,
            ).contains("refused: pid ${holder.pid} holds the lock but is not the app's java")
            assertThat(holder.process.isAlive).isTrue()
        }
    }

    @Test
    fun `the app's java is stopped with SIGTERM and the script waits for the lock`() {
        val version = clickRoot.resolve("0.1.90")
        val java = version.resolve("mail-demo/lib/runtime/bin/java").toPath()
        Files.createDirectories(java.parent)
        Files.createSymbolicLink(java, Path.of(ChildJvm.javaExecutable()))
        ChildJvm.start(
            holderMain,
            listOf(dataDirectory.path),
            java = "./mail-demo/lib/runtime/bin/java",
            workingDirectory = version,
        ).use { holder ->
            holder.awaitLine("READY")

            val testSubject = runScript()

            assertThat(testSubject.output).contains("stopping pid ${holder.pid} (version 0.1.90) with SIGTERM")
            assertThat(testSubject.output).contains("stopped pid ${holder.pid}")
            assertThat(testSubject.exitCode).isEqualTo(0)
            assertThat(holder.process.waitFor(5, TimeUnit.SECONDS)).isTrue()
            assertThat(holder.process.exitValue()).isEqualTo(SIGTERM_EXIT)
        }
        val next = InstanceLock.claim(dataDirectory.toPath())
        assertThat(next).isInstanceOf(InstanceLock.Claim.Acquired::class)
        (next as InstanceLock.Claim.Acquired).lock.close()
    }

    @Test
    fun `the script does not trust the pid in the file when the kernel names another holder`() {
        ChildJvm.start(holderMain, listOf(dataDirectory.path)).use { holder ->
            holder.awaitLine("READY")
            val bystander = ProcessBuilder("sleep", "60").start()
            try {
                // Rewrite the record without touching the lock (this process holds no lock on the file).
                dataDirectory.resolve(INSTANCE_LOCK_FILE).writeText("pid=${bystander.pid()}\n")

                val testSubject = runScript()

                assertThat(testSubject.exitCode).isEqualTo(2)
                assertThat(testSubject.output).contains("but the lock is held by pid ${holder.pid}")
                assertThat(bystander.isAlive).isTrue()
                assertThat(holder.process.isAlive).isTrue()
            } finally {
                bystander.destroyForcibly()
            }
        }
    }

    private class Result(val exitCode: Int, val output: String)

    private fun runScript(): Result {
        assertThat(Files.isRegularFile(script)).isTrue()
        val builder = ProcessBuilder("sh", script.toString()).redirectErrorStream(true)
        builder.environment().apply {
            put("HOME", home.path)
            put("XDG_DATA_HOME", dataHome.path)
            put("MAIL_TEST_MODE", "1")
            put("MAIL_DEMO_CLICK_ROOT", clickRoot.path)
        }
        val process = builder.start()
        val output = process.inputStream.bufferedReader().readText()
        assertThat(process.waitFor(SCRIPT_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue()
        assertThat(File(home, ".local").exists()).isFalse()
        return Result(process.exitValue(), output)
    }

    private companion object {
        const val SCRIPT_TIMEOUT_SECONDS = 40L
        const val SIGTERM_EXIT = 143
    }
}
