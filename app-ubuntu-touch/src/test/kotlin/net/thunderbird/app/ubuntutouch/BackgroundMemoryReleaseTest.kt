package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import assertk.assertions.isLessThan
import java.io.IOException
import org.junit.Test

class BackgroundMemoryReleaseTest {
    private class FakeControls : MemoryControls {
        val calls = mutableListOf<String>()
        val options = mutableMapOf("MinHeapFreeRatio" to "40", "MaxHeapFreeRatio" to "70")
        var failing = emptySet<String>()
        var onCollect: () -> Unit = {}

        private fun call(name: String) {
            calls += name
            if (name in failing) throw IOException("$name failed")
        }

        override fun vmOption(name: String) = options.getValue(name)

        override fun setVmOption(name: String, value: String) {
            // HotSpot's own rule: the minimum may not exceed the maximum.
            val min = if (name == "MinHeapFreeRatio") value else options.getValue("MinHeapFreeRatio")
            val max = if (name == "MaxHeapFreeRatio") value else options.getValue("MaxHeapFreeRatio")
            require(min.toInt() <= max.toInt()) { "$name=$value: min $min above max $max" }
            calls += "$name=$value"
            options[name] = value
        }

        override fun collect() {
            call("collect")
            onCollect()
        }

        override fun purgeRenderCaches() = call("purge")
        override fun trimNativeHeap() = call("trim")
        override fun residentBytes(): Long = 100L * 1024 * 1024
    }

    private val controls = FakeControls()
    private val log = mutableListOf<String>()
    private val pending = mutableListOf<() -> Unit>()
    private val release = BackgroundMemoryRelease(controls, log::add, start = { pending += it })

    private fun runPending() {
        while (pending.isNotEmpty()) pending.removeAt(0)()
    }

    @Test
    fun `leaving the foreground shrinks the heap, then purges render caches and trims the native heap`() {
        release.onForeground(false)
        runPending()

        assertThat(controls.calls).containsExactly(
            "MinHeapFreeRatio=0",
            "MaxHeapFreeRatio=10",
            "collect",
            "MaxHeapFreeRatio=70",
            "MinHeapFreeRatio=40",
            "purge",
            "trim",
        )
        assertThat(controls.options).isEqualTo(mapOf("MinHeapFreeRatio" to "40", "MaxHeapFreeRatio" to "70"))
        assertThat(log).containsExactly(
            "Mail: background memory release (heap, render caches, native heap): resident 100 -> 100 MiB",
        )
    }

    @Test
    fun `the release is recorded in the diagnostic log`() {
        val file = kotlin.io.path.createTempFile("release", ".log")
        try {
            val testSubject =
                BackgroundMemoryRelease(controls, log::add, SyncDiagnosticLog(file), start = { pending += it })
            testSubject.onForeground(false)
            runPending()
            assertThat(java.nio.file.Files.readString(file).substringAfter(' ').substringBefore(" ms="))
                .isEqualTo("background-release steps=heap,render-caches,native-heap rss-before=100MiB rss-after=100MiB")
        } finally {
            java.nio.file.Files.deleteIfExists(file)
        }
    }

    @Test
    fun `returning to the foreground does nothing`() {
        release.onForeground(true)
        runPending()

        assertThat(controls.calls).isEmpty()
    }

    @Test
    fun `returning to the foreground during the release skips the steps not yet started`() {
        controls.onCollect = { release.onForeground(true) }
        release.onForeground(false)
        runPending()

        assertThat(controls.calls).containsExactly(
            "MinHeapFreeRatio=0",
            "MaxHeapFreeRatio=10",
            "collect",
            "MaxHeapFreeRatio=70",
            "MinHeapFreeRatio=40",
        )
    }

    @Test
    fun `a failed collection still restores the ratios, and the other steps still run`() {
        controls.failing = setOf("collect", "purge")
        release.onForeground(false)
        runPending()

        assertThat(controls.options).isEqualTo(mapOf("MinHeapFreeRatio" to "40", "MaxHeapFreeRatio" to "70"))
        assertThat(controls.calls.last()).isEqualTo("trim")
        assertThat(log.count { it.startsWith("Mail: memory release, ") }).isEqualTo(2)
    }

    @Test
    fun `leaving again while a release runs does not start a second one, and a later departure does`() {
        release.onForeground(false)
        release.onForeground(true)
        release.onForeground(false)
        assertThat(pending.size).isEqualTo(1)
        runPending()

        release.onForeground(true)
        release.onForeground(false)
        assertThat(pending.size).isEqualTo(1)
        runPending()
        assertThat(controls.calls.count { it == "collect" }).isEqualTo(2)
    }

    @Test
    fun `a thread that cannot start leaves the next departure free to try`() {
        var refuse = true
        val release = BackgroundMemoryRelease(controls, log::add, start = {
            if (refuse) throw OutOfMemoryError("unable to create native thread") else pending += it
        })
        release.onForeground(false)
        refuse = false
        release.onForeground(false)
        runPending()

        assertThat(controls.calls.count { it == "collect" }).isEqualTo(1)
        assertThat(log.first())
            .isEqualTo("Mail: memory release not started: java.lang.OutOfMemoryError: unable to create native thread")
    }

    /**
     * The real controls, in a JVM started with the launcher's collector and a small initial heap: every step runs
     * without a failure (a failure would be logged before the summary), the heap shrinks in one release, and the
     * ratios are back.
     */
    @Test
    fun `the real JVM controls shrink an inflated heap in one release and restore the ratios`() {
        val options = listOf("-XX:+UseSerialGC", "-XX:-ShrinkHeapInSteps", "-Xms16m", "-Xmx512m")
        ChildJvm.start(MemoryReleaseMain::class.java.name, emptyList(), jvmArgs = options).use { child ->
            assertThat(child.awaitLine("LOG").substringBefore(": resident"))
                .isEqualTo("LOG Mail: background memory release (heap, render caches, native heap)")
            assertThat(child.awaitLine("RATIOS")).isEqualTo("RATIOS 40 70")
            val (before, after) = child.awaitLine("COMMITTED").split(" ").drop(1).map(String::toInt)
            assertThat(before).isGreaterThan(INFLATED_MIB)
            assertThat(after).isLessThan(SHRUNK_MIB)
        }
    }

    private companion object {
        /** Ninety-six MiB went in; the heap must have grown past most of it. */
        const val INFLATED_MIB = 64

        /** Well below what was inflated, though above the 16 MiB floor. */
        const val SHRUNK_MIB = 40
    }
}
