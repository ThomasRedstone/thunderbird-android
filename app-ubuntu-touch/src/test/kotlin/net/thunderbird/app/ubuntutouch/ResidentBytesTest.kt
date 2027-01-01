package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import org.junit.Test

class ResidentBytesTest {
    @Test
    fun `VmRSS of a status file is read in bytes`() {
        val status = "Name:\tjava\nVmHWM:\t  548008 kB\nVmRSS:\t   37784 kB\nVmSwap:\t  229748 kB\n"

        assertThat(residentBytesFromStatus(status)).isEqualTo(37_784L * 1024)
    }

    @Test
    fun `a status file without VmRSS gives null`() {
        assertThat(residentBytesFromStatus("Name:\tkthreadd\nState:\tS (sleeping)\n")).isNull()
    }

    @Test
    fun `the running process's resident memory is read from its status file`() {
        assertThat(JvmMemoryControls.residentBytes()).isNotNull()
    }
}
