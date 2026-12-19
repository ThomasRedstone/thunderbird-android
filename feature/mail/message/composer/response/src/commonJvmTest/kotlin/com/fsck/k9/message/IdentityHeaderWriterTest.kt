@file:Suppress("FunctionNaming", "MagicNumber")

package com.fsck.k9.message

import assertk.assertThat
import assertk.assertions.isEqualTo
import net.thunderbird.components.core.logging.testing.TestLogger
import org.junit.Test

class IdentityHeaderWriterTest {
    @Test
    fun `the parser reads back what the writer wrote`() {
        val value = IdentityHeaderWriter.build(bodyLength = 12, name = "Jane Doe", email = "jane+x@example.org")

        val parsed = IdentityHeaderParser.parse(value, TestLogger())

        assertThat(parsed[IdentityField.LENGTH]).isEqualTo("12")
        assertThat(parsed[IdentityField.NAME]).isEqualTo("Jane Doe")
        assertThat(parsed[IdentityField.EMAIL]).isEqualTo("jane+x@example.org")
        assertThat(parsed[IdentityField.QUOTED_TEXT_MODE]).isEqualTo("SHOW")
    }

    @Test
    fun `a long value is folded like Thunderbird folds it and still parses`() {
        val name = "N".repeat(200)

        val value = IdentityHeaderWriter.build(bodyLength = 1, name = name, email = "a@example.org")

        assertThat(value.contains("\r\n ")).isEqualTo(true)
        assertThat(value.split("\r\n").all { it.length <= 72 }).isEqualTo(true)
        assertThat(IdentityHeaderParser.parse(value, TestLogger())[IdentityField.NAME]).isEqualTo(name)
    }
}
