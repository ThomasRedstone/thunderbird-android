package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import org.junit.Test

class KeyboardProbeTest {
    private val testMode = TestMode(setOf("127.0.0.1"))

    @Test
    fun `the keyboard path is only requested in test mode and only with the switch`() {
        val on = mapOf(TEST_MALIIT_VARIABLE to "1")
        assertThat(testMaliitRequested(testMode, on)).isTrue()
        assertThat(testMaliitRequested(null, on)).isFalse()
        assertThat(testMaliitRequested(testMode, emptyMap())).isFalse()
        assertThat(testMaliitRequested(testMode, mapOf(TEST_MALIIT_VARIABLE to "0"))).isFalse()
    }

    @Test
    fun `the probe is only on in test mode with a file`() {
        val file = mapOf(TEST_KEYBOARD_PROBE_VARIABLE to "/nonexistent/probe.tsv")
        assertThat(keyboardProbeFromEnvironment(null, file)).isNull()
        assertThat(keyboardProbeFromEnvironment(testMode, emptyMap())).isNull()
        assertThat(keyboardProbeFromEnvironment(testMode, mapOf(TEST_KEYBOARD_PROBE_VARIABLE to " "))).isNull()
    }
}
