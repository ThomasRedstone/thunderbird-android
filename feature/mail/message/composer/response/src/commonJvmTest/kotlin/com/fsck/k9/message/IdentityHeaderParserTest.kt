@file:Suppress("FunctionNaming", "MagicNumber")

package com.fsck.k9.message

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEmpty
import com.fsck.k9.mail.filter.Base64
import net.thunderbird.components.core.logging.testing.TestLogger
import org.junit.Test

class IdentityHeaderParserTest {
    @Test
    fun `folded header value`() {
        val input = """
            |!l=10&o=0&qs=PREFIX&f=TEXT&s=aaaaaaaaaaaaaaaaaaaaaaaa
            | aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
            | aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
            | aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
            | aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
            | aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
            | aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
            | aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
            | aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
            | aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
            | aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
            | aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
            | aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
            | aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
            | aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa&p=0&q=NONE
        """.trimMargin().replace("\n", "\r\n")

        val result = IdentityHeaderParser.parse(input, TestLogger())

        assertThat(result).contains(IdentityField.SIGNATURE, "a".repeat(1000))
    }

    @Test
    fun `new style identity is percent decoded`() {
        val result = IdentityHeaderParser.parse("!l=10&n=Jane+Doe&e=jane%40example.org&q=SHOW", TestLogger())

        assertThat(result).contains(IdentityField.NAME, "Jane Doe")
        assertThat(result).contains(IdentityField.EMAIL, "jane@example.org")
        assertThat(result).contains(IdentityField.QUOTED_TEXT_MODE, "SHOW")
    }

    @Test
    fun `legacy identity is base64 decoded`() {
        val input = listOf("12", "sig", "Jane", "jane@example.org", "HIDE")
            .joinToString(":") { Base64.encode(it) }

        val result = IdentityHeaderParser.parse(input, TestLogger())

        assertThat(result).contains(IdentityField.LENGTH, "12")
        assertThat(result).contains(IdentityField.EMAIL, "jane@example.org")
        assertThat(result).contains(IdentityField.QUOTED_TEXT_MODE, "HIDE")
    }

    @Test
    fun `empty input gives an empty map`() {
        assertThat(IdentityHeaderParser.parse(null, TestLogger())).isEmpty()
        assertThat(IdentityHeaderParser.parse("", TestLogger())).isEmpty()
    }
}
