package net.thunderbird.feature.mail.message.reader.api.domain

import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlin.test.Test

class ReaderSizeTest {
    @Test
    fun `sizes match the Android formatter at every boundary`() {
        assertThat(formatReaderSize(0)).isEqualTo("0 B")
        assertThat(formatReaderSize(999)).isEqualTo("999 B")
        assertThat(formatReaderSize(1000)).isEqualTo("1.0 kB")
        assertThat(formatReaderSize(999_949)).isEqualTo("999.9 kB")
        assertThat(formatReaderSize(999_950)).isEqualTo("1.0 MB")
        assertThat(formatReaderSize(999_949_999)).isEqualTo("999.9 MB")
        assertThat(formatReaderSize(999_950_000)).isEqualTo("1.0 GB")
        assertThat(formatReaderSize(2_000_000_000_000L)).isEqualTo("2000.0 GB")
    }

    @Test
    fun `units are chosen by the shared thresholds`() {
        assertThat(readerSize(999).unit).isEqualTo(ReaderSizeUnit.BYTES)
        assertThat(readerSize(999_950).unit).isEqualTo(ReaderSizeUnit.MEGABYTES)
    }
}
