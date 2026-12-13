package net.thunderbird.feature.mail.message.reader.api.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlin.test.Test

class MessageReaderNavigationTest {
    @Test
    fun `adjacent messages follow current folder order`() {
        val messages = listOf("new", "current", "old")

        assertThat(adjacentMessage(messages, "current", -1)).isEqualTo("new")
        assertThat(adjacentMessage(messages, "current", 1)).isEqualTo("old")
    }

    @Test
    fun `missing message or list edge has no neighbor`() {
        val messages = listOf("first", "last")

        assertThat(adjacentMessage(messages, "missing", 1)).isNull()
        assertThat(adjacentMessage(messages, "first", -1)).isNull()
        assertThat(adjacentMessage(messages, "last", 1)).isNull()
    }
}
