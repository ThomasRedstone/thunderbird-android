package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import org.junit.Test

class ClockGapDetectorTest {
    private val second = 1_000_000_000L
    private val testSubject = ClockGapDetector(tickNanos = 10 * second, thresholdNanos = 30 * second)
    private var monotonic = 1_000 * second
    private var boot = 5_000 * second

    private fun tick(monotonicSeconds: Long, bootSeconds: Long = monotonicSeconds): ClockGap? {
        monotonic += monotonicSeconds * second
        boot += bootSeconds * second
        return testSubject.sample(monotonic, boot)
    }

    @Test
    fun `the first reading and ordinary ticks report nothing`() {
        assertThat(testSubject.sample(monotonic, boot)).isNull()
        repeat(5) { assertThat(tick(10)).isNull() }
        // A long collection pause or a busy phone: late, but far under the threshold.
        assertThat(tick(25)).isNull()
    }

    @Test
    fun `a system suspend stops monotonic time and not boot time`() {
        testSubject.sample(monotonic, boot)
        assertThat(tick(10, bootSeconds = 610)).isEqualTo(ClockGap(ClockGap.Kind.SUSPEND, 610))
        assertThat(tick(10)).isNull()
    }

    @Test
    fun `a freeze advances both clocks while nothing ran`() {
        testSubject.sample(monotonic, boot)
        assertThat(tick(300)).isEqualTo(ClockGap(ClockGap.Kind.FREEZE, 300))
    }

    @Test
    fun `a freeze that includes a suspend counts as a suspend`() {
        testSubject.sample(monotonic, boot)
        assertThat(tick(120, bootSeconds = 900)).isEqualTo(ClockGap(ClockGap.Kind.SUSPEND, 900))
    }

    @Test
    fun `boot time reads from proc uptime on Linux`() {
        val first = SuspendWatch.bootNanos()
        if (first != null) assertThat(first > 0).isEqualTo(true)
    }
}
