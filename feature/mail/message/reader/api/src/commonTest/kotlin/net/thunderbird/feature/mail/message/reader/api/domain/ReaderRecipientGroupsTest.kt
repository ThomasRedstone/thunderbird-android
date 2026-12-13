package net.thunderbird.feature.mail.message.reader.api.domain

import kotlin.test.Test
import kotlin.test.assertEquals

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

        assertEquals(listOf(ReaderRecipientKind.To, ReaderRecipientKind.Bcc), groups.map { it.kind })
        assertEquals(listOf("Alice", "me"), groups[0].names)
        assertEquals(listOf("bob@example.org"), groups[1].names)
    }
}
