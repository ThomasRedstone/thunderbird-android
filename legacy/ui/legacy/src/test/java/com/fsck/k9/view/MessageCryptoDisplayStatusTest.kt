package com.fsck.k9.view

import assertk.assertThat
import assertk.assertions.isEqualTo
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderCryptoStatus
import org.junit.Test

class MessageCryptoDisplayStatusTest {
    @Test
    fun `shared model has exactly the Android statuses`() {
        assertThat(ReaderCryptoStatus.entries.map { it.name })
            .isEqualTo(MessageCryptoDisplayStatus.entries.map { it.name })
    }

    @Test
    fun `enabled flag matches the shared model`() {
        MessageCryptoDisplayStatus.entries.forEach {
            assertThat(it.isEnabled).isEqualTo(ReaderCryptoStatus.valueOf(it.name).isEnabled)
        }
    }
}
