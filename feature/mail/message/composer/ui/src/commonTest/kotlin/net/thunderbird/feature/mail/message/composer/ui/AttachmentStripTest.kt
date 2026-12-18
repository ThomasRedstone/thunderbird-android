package net.thunderbird.feature.mail.message.composer.ui

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlin.test.Test

class AttachmentStripTest {
    @Test
    fun `sizes use bytes, KB and MB`() {
        assertThat(formatAttachmentSize(0)).isEqualTo("0 B")
        assertThat(formatAttachmentSize(1023)).isEqualTo("1023 B")
        assertThat(formatAttachmentSize(1536)).isEqualTo("1.5 KB")
        assertThat(formatAttachmentSize(5L * 1024 * 1024 + 512 * 1024)).isEqualTo("5.5 MB")
    }

    @Test
    fun `the warning appears from 80 percent and when over the limit`() {
        val limit = 10L * 1024 * 1024
        assertThat(attachmentLimitWarning(limit / 2, limit)).isNull()
        assertThat(attachmentLimitWarning(limit * 8 / 10, limit)!!).contains("8.0 MB of the 10.0 MB")
        assertThat(attachmentLimitWarning(limit + 1, limit)!!).contains("over the 10.0 MB limit")
        assertThat(attachmentLimitWarning(1, 0)).isNull()
    }
}
