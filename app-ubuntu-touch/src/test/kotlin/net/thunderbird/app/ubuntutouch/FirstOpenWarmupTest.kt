package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsAtLeast
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isGreaterThan
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import assertk.assertions.isTrue
import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.TimeUnit
import org.junit.Test

class FirstOpenWarmupTest {
    private val loaded: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val logged: MutableList<String> = Collections.synchronizedList(mutableListOf())

    private fun warmup(
        names: List<String> = listOf("a.A", "b.B"),
        available: Long? = 3L * GIB,
        load: (String) -> Unit = { loaded += it },
    ) = FirstOpenWarmup(
        classNames = { names },
        availableBytes = { available },
        load = load,
        log = { logged += it },
    )

    @Test
    fun `nothing loads until start-up has settled, then everything does`() {
        val warmup = warmup()

        val outcome = warmup.start(fallbackMillis = 60_000, settleMillis = 0)
        Thread.sleep(200)
        assertThat(outcome.isDone).isFalse()
        assertThat(loaded).isEmpty()

        warmup.idle()

        assertThat(outcome.get(5, TimeUnit.SECONDS)).isEqualTo(FirstOpenWarmup.Outcome.Warmed(loaded = 2, missing = 0))
        assertThat(loaded).containsExactly("a.A", "b.B")
    }

    @Test
    fun `without a settled signal it loads after the fallback`() {
        val outcome = warmup().start(fallbackMillis = 50, settleMillis = 0)

        assertThat(outcome.get(5, TimeUnit.SECONDS)).isEqualTo(FirstOpenWarmup.Outcome.Warmed(loaded = 2, missing = 0))
    }

    @Test
    fun `it waits the settle time after the signal`() {
        val warmup = warmup().apply { idle() }
        val began = System.nanoTime()

        warmup.start(fallbackMillis = 60_000, settleMillis = 300).get(5, TimeUnit.SECONDS)

        assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - began)).isGreaterThan(299L)
    }

    @Test
    fun `it runs once, on a low-priority daemon thread of its own`() {
        var thread: Thread? = null
        val warmup = warmup(load = { thread = Thread.currentThread() }).apply { idle() }

        warmup.start(settleMillis = 0).get(5, TimeUnit.SECONDS)
        val second = warmup.start(settleMillis = 0)

        assertThat(second.getNow(null)).isEqualTo(FirstOpenWarmup.Outcome.AlreadyStarted)
        val worker = checkNotNull(thread)
        assertThat(worker.name).isEqualTo("first-open-warmup")
        assertThat(worker.isDaemon).isTrue()
        assertThat(worker.priority).isEqualTo(Thread.MIN_PRIORITY)
    }

    @Test
    fun `with memory short it loads nothing`() {
        val outcome = warmup(available = FirstOpenWarmup.MIN_AVAILABLE_BYTES - 1).warm()

        assertThat(outcome).isEqualTo(FirstOpenWarmup.Outcome.Skipped(FirstOpenWarmup.MIN_AVAILABLE_BYTES - 1))
        assertThat(loaded).isEmpty()
        assertThat(logged.single()).contains("not loaded")
    }

    @Test
    fun `at the threshold, or when availability cannot be read, it loads`() {
        assertThat(warmup(available = FirstOpenWarmup.MIN_AVAILABLE_BYTES).warm())
            .isInstanceOf(FirstOpenWarmup.Outcome.Warmed::class)
        assertThat(warmup(available = null).warm()).isInstanceOf(FirstOpenWarmup.Outcome.Warmed::class)
        assertThat(loaded).containsExactly("a.A", "b.B", "a.A", "b.B")
    }

    @Test
    fun `the threshold is a gibibyte, well under the phone's usual three gigabytes`() {
        assertThat(FirstOpenWarmup.MIN_AVAILABLE_BYTES).isEqualTo(GIB)
    }

    @Test
    fun `a class that is gone is counted and the rest still load`() {
        val outcome = FirstOpenWarmup(
            classNames = { listOf("java.lang.String", "no.such.Gone", "java.util.List") },
            availableBytes = { null },
            log = { logged += it },
        ).warm()

        assertThat(outcome).isEqualTo(FirstOpenWarmup.Outcome.Warmed(loaded = 2, missing = 1))
        assertThat(logged.single()).contains("(1 missing)")
    }

    @Test
    fun `MemAvailable is read in bytes from meminfo`() {
        val meminfo = listOf(
            "MemTotal:       16000000 kB",
            "MemFree:          500000 kB",
            "MemAvailable:    3145728 kB",
        )

        assertThat(FirstOpenWarmup.parseMemAvailable(meminfo)).isEqualTo(3L * GIB)
        assertThat(FirstOpenWarmup.parseMemAvailable(meminfo.take(2))).isNull()
        assertThat(FirstOpenWarmup.parseMemAvailable(listOf("MemAvailable: lots"))).isNull()
        assertThat(FirstOpenWarmup.parseMemAvailable(listOf("MemAvailable: 12 MB"))).isNull()
    }

    @Test
    fun `an unreadable meminfo reads as unknown`() {
        val dir = Files.createTempDirectory("meminfo")
        try {
            assertThat(FirstOpenWarmup.readMemAvailable(dir.resolve("absent"))).isNull()
            val file = Files.writeString(dir.resolve("meminfo"), "MemAvailable:    2048 kB\n")
            assertThat(FirstOpenWarmup.readMemAvailable(file)).isEqualTo(2L * 1024 * 1024)
            Files.delete(file)
        } finally {
            Files.delete(dir)
        }
    }

    @Test
    fun `the class list skips comments, blank lines and repeats`() {
        val lines = listOf("# header", "", "a.A", "  b.B  # why", "a.A", "   ")

        assertThat(FirstOpenWarmup.parseClassList(lines)).containsExactly("a.A", "b.B")
    }

    @Test
    fun `every listed class exists`() = assertEveryClassExists(FirstOpenWarmup.CLASS_LIST)

    @Test
    fun `every class listed for the setup wizard exists`() = assertEveryClassExists(FirstOpenWarmup.SETUP_CLASS_LIST)

    private fun assertEveryClassExists(list: String) {
        val names = FirstOpenWarmup.listedClasses(list)
        val loader = FirstOpenWarmup::class.java.classLoader

        val missing = names.filter { runCatching { Class.forName(it, false, loader) }.isFailure }

        assertThat(names.size).isGreaterThan(MIN_LISTED)
        // Regenerate with scripts/first-open-classes.sh when a screen changes: see the list's header.
        assertThat(missing).isEmpty()
    }

    @Test
    fun `the setup wizard's list holds its first page`() {
        assertThat(FirstOpenWarmup.listedClasses(FirstOpenWarmup.SETUP_CLASS_LIST)).contains(
            "app.k9mail.feature.account.setup.navigation.AccountSetupNavHostKt",
        )
    }

    @Test
    fun `its log lines name the list`() {
        FirstOpenWarmup(classNames = { emptyList() }, availableBytes = { null }, log = { logged += it }, what = "setup")
            .warm()

        assertThat(logged.single()).contains("Mail: setup classes loaded: 0")
    }

    @Test
    fun `the list holds the server settings page classes the freeze was traced to`() {
        assertThat(FirstOpenWarmup.listedClasses()).containsAtLeast(
            "net.thunderbird.feature.account.server.settings.ui.incoming.content.IncomingFormItemsKt",
            "net.thunderbird.components.ui.bolt.molecule.input.TextInputKt",
            "net.thunderbird.components.ui.bolt.atom.textfield.TextFieldOutlinedKt",
            "androidx.compose.material3.OutlinedTextFieldKt",
            "androidx.compose.material3.OutlinedTextFieldDefaults",
            "androidx.compose.material3.internal.TextFieldImplKt",
        )
    }

    private companion object {
        const val GIB = 1024L * 1024 * 1024
        const val MIN_LISTED = 1000
    }
}
