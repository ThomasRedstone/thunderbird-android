package net.thunderbird.feature.mail.message.reader.api.domain

import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlin.test.Test

class ReaderRecipientGroupsTest {
    private val me = ReaderAddress("me@example.org")
    private val alice = ReaderAddress("alice@example.org", "Alice")

    @Test
    fun `groups keep header order, name the identity me and drop empty headers`() {
        val groups = expandedRecipientGroups(
            to = listOf(alice, me),
            cc = emptyList(),
            bcc = listOf(ReaderAddress("bob@example.org")),
            isIdentity = { it.address == me.address },
            formatter = ReaderRecipientFormatter("me"),
            meText = "me",
        )

        assertThat(groups.map { it.kind }).isEqualTo(listOf(ReaderRecipientKind.To, ReaderRecipientKind.Bcc))
        assertThat(groups[0].names).isEqualTo(listOf("Alice", "me"))
        assertThat(groups[1].names).isEqualTo(listOf("bob@example.org"))
    }
}
