@file:Suppress("FunctionNaming")

package net.thunderbird.feature.mail.message.composer.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlin.test.Test

class IdentityOptionTest {
    private val identities = listOf(
        IdentityOption("Jane", "jane@example.org"),
        IdentityOption(null, "work@example.org", "Work"),
    )

    @Test
    fun `label shows the name and address or just the address`() {
        assertThat(identities[0].label).isEqualTo("Jane <jane@example.org>")
        assertThat(identities[1].label).isEqualTo("work@example.org")
    }

    @Test
    fun `a reply to a known address selects that identity otherwise the default`() {
        assertThat(identities.indexOfAddress("WORK@example.org")).isEqualTo(1)
        assertThat(identities.indexOfAddress("other@example.org")).isEqualTo(0)
        assertThat(identities.indexOfAddress(null)).isEqualTo(0)
    }
}
