package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.doesNotContain
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LifecycleDiagnosticsTest {
    @get:Rule
    val directory = TemporaryFolder()

    private val file by lazy { directory.root.toPath().resolve("sync-diagnostics.log") }

    private fun entries() = Files.readAllLines(file).map { it.substringAfter(' ') }

    @Test
    fun `each change is recorded with its cause and the resident memory`() = runTest {
        val lifecycle = MailWindowLifecycle(backgroundScope)
        var resident = 400L * 1024 * 1024
        LifecycleDiagnostics(SyncDiagnosticLog(file), { resident }, io = Runnable::run).attach(lifecycle)

        lifecycle.background(LifecycleCause.FOCUS_LOST)
        resident = 330L * 1024 * 1024
        lifecycle.resumed(ClockGap(ClockGap.Kind.FREEZE, 300))
        lifecycle.foreground(LifecycleCause.FOCUS_GAINED)
        lifecycle.background(LifecycleCause.ICONIFIED)
        lifecycle.foreground(LifecycleCause.DEICONIFIED)
        lifecycle.resumed(ClockGap(ClockGap.Kind.SUSPEND, 610))

        assertThat(entries()).containsExactly(
            "background cause=focus-lost rss=400MiB",
            "resumed after=freeze secs=300 foreground=false",
            "foreground cause=focus-gained rss=330MiB",
            "background cause=iconified rss=330MiB",
            "foreground cause=deiconified rss=330MiB",
            "resumed after=suspend secs=610 foreground=true",
        )
    }

    @Test
    fun `the memory release records its steps and the memory before and after, and nothing else`() {
        val log = SyncDiagnosticLog(file)
        log.memoryReleased(listOf("heap", "render-caches", "native-heap"), 435, 372, 840)
        log.memoryReleased(emptyList(), 435, 435, 0)
        log.transition(foreground = false, LifecycleCause.HELPER_INACTIVE, null)

        assertThat(entries()).containsExactly(
            "background-release steps=heap,render-caches,native-heap rss-before=435MiB rss-after=372MiB ms=840",
            "background-release steps=none rss-before=435MiB rss-after=435MiB ms=0",
            "background cause=helper-inactive",
        )
        assertThat(Files.readString(file)).doesNotContain("@")
    }

    @Test
    fun `an alive entry gives resident memory, heap in use, the foreground state and uptime`() = runTest {
        val lifecycle = MailWindowLifecycle(backgroundScope)
        val testSubject = LifecycleDiagnostics(
            SyncDiagnosticLog(file),
            residentBytes = { 390L * 1024 * 1024 },
            heapUsedBytes = { 61L * 1024 * 1024 },
            upMillis = { 301_200 },
            io = Runnable::run,
        )
        testSubject.attach(lifecycle)

        testSubject.alive()
        lifecycle.background(LifecycleCause.ICONIFIED)
        testSubject.alive()

        assertThat(entries()).containsExactly(
            "alive rss=390MiB heap=61MiB foreground=true up=301s",
            "background cause=iconified rss=390MiB",
            "alive rss=390MiB heap=61MiB foreground=false up=301s",
        )
    }
}
