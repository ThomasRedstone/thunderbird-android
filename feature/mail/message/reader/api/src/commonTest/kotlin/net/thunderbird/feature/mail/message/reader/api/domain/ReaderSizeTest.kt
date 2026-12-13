package net.thunderbird.feature.mail.message.reader.api.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class ReaderSizeTest {
    @Test
    fun `sizes match the Android formatter at every boundary`() {
        assertEquals("0 B", formatReaderSize(0))
        assertEquals("999 B", formatReaderSize(999))
        assertEquals("1.0 kB", formatReaderSize(1000))
        assertEquals("999.9 kB", formatReaderSize(999_949))
        assertEquals("1.0 MB", formatReaderSize(999_950))
        assertEquals("999.9 MB", formatReaderSize(999_949_999))
        assertEquals("1.0 GB", formatReaderSize(999_950_000))
        assertEquals("2000.0 GB", formatReaderSize(2_000_000_000_000L))
    }

    @Test
    fun `units are chosen by the shared thresholds`() {
        assertEquals(ReaderSizeUnit.BYTES, readerSize(999).unit)
        assertEquals(ReaderSizeUnit.MEGABYTES, readerSize(999_950).unit)
    }
}
