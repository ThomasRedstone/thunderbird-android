package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.endsWith
import assertk.assertions.hasSize
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import java.io.IOException
import java.nio.file.Files
import net.thunderbird.app.ubuntutouch.SyncDiagnosticLog.Companion.classChain
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SyncDiagnosticLogTest {
    @get:Rule
    val directory = TemporaryFolder()

    @Test
    fun `records steps with counts and error classes but no folder names or error messages`() {
        val file = directory.root.toPath().resolve("sync.log")
        val testSubject = SyncDiagnosticLog(file)

        testSubject.engineStarted("9.9.9")
        testSubject.stepStarted("sync", "INBOX", 100)
        testSubject.stepFinished("sync", System.currentTimeMillis(), "INBOX", 120)
        testSubject.stepStarted("sync", "Private/Medical", 3)
        testSubject.stepFailed(
            "sync",
            System.currentTimeMillis(),
            IllegalStateException("imap.example.com said no", IOException("for someone@example.com")),
            "Private/Medical",
        )

        val lines = Files.readAllLines(file)
        assertThat(lines).hasSize(5)
        assertThat(lines[0]).endsWith("engine-start version=9.9.9")
        assertThat(lines[1]).endsWith("start step=sync folder=inbox local=100")
        assertThat(lines[2]).contains("end step=sync folder=inbox local=120 ms=")
        assertThat(lines[3]).endsWith("start step=sync folder=other local=3")
        assertThat(lines[4]).endsWith("error=IllegalStateException<IOException")
        val text = Files.readString(file)
        assertThat(text).doesNotContain("Private")
        assertThat(text).doesNotContain("example")
    }

    @Test
    fun `keeps one previous file once the log grows past its limit`() {
        val file = directory.root.toPath().resolve("sync.log")
        val testSubject = SyncDiagnosticLog(file)

        repeat(6_000) { testSubject.stepStarted("sync", "INBOX", it) }

        assertThat(Files.exists(file.resolveSibling("sync.log.1"))).isTrue()
        assertThat(Files.size(file) < 300 * 1024L).isTrue()
    }

    @Test
    fun `a log that cannot be written never fails the caller`() {
        val file = directory.newFolder("a-directory").toPath()
        val testSubject = SyncDiagnosticLog(file)

        testSubject.stepStarted("sync", "INBOX", 1)

        assertThat(Files.isRegularFile(file)).isFalse()
    }

    @Test
    fun `an error wrapped in a copy of itself is named once`() {
        val recovered = IOException("copy", IOException("original", IllegalStateException("cause")))

        assertThat(recovered.classChain()).isEqualTo("IOException<IllegalStateException")
    }
}
