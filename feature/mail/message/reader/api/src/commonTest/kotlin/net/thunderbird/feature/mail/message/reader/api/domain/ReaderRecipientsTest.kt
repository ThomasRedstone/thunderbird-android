package net.thunderbird.feature.mail.message.reader.api.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class ReaderRecipientsTest {
    private val formatter = ReaderRecipientFormatter(meText = "me")
    private val me = ReaderAddress("me@example.org", "Me Myself")
    private val alice = ReaderAddress("alice@example.org", "Alice")
    private val bob = ReaderAddress("bob@example.org")

    @Test
    fun `personal name is preferred over the address`() {
        assertEquals("Alice", formatter.displayName(alice))
        assertEquals("bob@example.org", formatter.displayName(bob))
    }

    @Test
    fun `blank or me personal names fall back to the address`() {
        assertEquals("bob@example.org", formatter.displayName(ReaderAddress("bob@example.org", "  ")))
        assertEquals("bob@example.org", formatter.displayName(ReaderAddress("bob@example.org", "ME")))
    }

    @Test
    fun `personal name that looks like another address is not trusted`() {
        val spoof = ReaderAddress("mallory@example.org", "ceo@bank.example")
        assertEquals("mallory@example.org", formatter.displayName(spoof))
        val commented = ReaderAddress("u@example.org", "username (@username)")
        assertEquals("username (@username)", formatter.displayName(commented))
        assertEquals("@username", formatter.displayName(ReaderAddress("u@example.org", "@username")))
    }

    @Test
    fun `names are hidden when correspondent names are off`() {
        val addressesOnly = ReaderRecipientFormatter("me", showCorrespondentNames = false)
        assertEquals("alice@example.org", addressesOnly.displayName(alice))
    }

    @Test
    fun `own identity comes first as me and is not repeated`() {
        val result = extract(to = listOf(alice, me), cc = listOf(bob))

        assertEquals(listOf("me", "Alice", "bob@example.org"), result.recipientNames)
        assertEquals(3, result.numberOfRecipients)
        assertEquals("me, Alice, bob@example.org", result.summary())
    }

    @Test
    fun `list is truncated and the remainder is counted`() {
        val others = listOf(ReaderAddress("c@example.org"), ReaderAddress("d@example.org"))
        val result = extract(to = listOf(alice, bob) + others, max = 2)

        assertEquals(listOf("Alice", "bob@example.org"), result.recipientNames)
        assertEquals("Alice, bob@example.org, +2", result.summary())
    }

    @Test
    fun `identity takes one of the display slots`() {
        val result = extract(to = listOf(alice, bob), cc = listOf(me), max = 2)

        assertEquals(listOf("me", "Alice"), result.recipientNames)
        assertEquals("me, Alice, +1", result.summary())
    }

    @Test
    fun `no recipients gives an empty summary`() {
        assertEquals("", extract().summary())
    }

    private fun extract(
        to: List<ReaderAddress> = emptyList(),
        cc: List<ReaderAddress> = emptyList(),
        max: Int = 5,
    ) = extractDisplayRecipients(
        to = to,
        cc = cc,
        bcc = emptyList(),
        isIdentity = { it.address == me.address },
        identityName = { "me" },
        displayName = formatter::displayName,
        maxNumberOfDisplayRecipients = max,
    )
}
