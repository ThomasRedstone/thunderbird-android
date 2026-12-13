package net.thunderbird.feature.mail.message.reader.api.domain

import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlin.test.Test

class ReaderRecipientsTest {
    private val formatter = ReaderRecipientFormatter(meText = "me")
    private val me = ReaderAddress("me@example.org", "Me Myself")
    private val alice = ReaderAddress("alice@example.org", "Alice")
    private val bob = ReaderAddress("bob@example.org")

    @Test
    fun `personal name is preferred over the address`() {
        assertThat(formatter.displayName(alice)).isEqualTo("Alice")
        assertThat(formatter.displayName(bob)).isEqualTo("bob@example.org")
    }

    @Test
    fun `blank or me personal names fall back to the address`() {
        assertThat(formatter.displayName(ReaderAddress("bob@example.org", "  "))).isEqualTo("bob@example.org")
        assertThat(formatter.displayName(ReaderAddress("bob@example.org", "ME"))).isEqualTo("bob@example.org")
    }

    @Test
    fun `personal name that looks like another address is not trusted`() {
        val spoof = ReaderAddress("mallory@example.org", "ceo@bank.example")
        assertThat(formatter.displayName(spoof)).isEqualTo("mallory@example.org")
        val commented = ReaderAddress("u@example.org", "username (@username)")
        assertThat(formatter.displayName(commented)).isEqualTo("username (@username)")
        assertThat(formatter.displayName(ReaderAddress("u@example.org", "@username"))).isEqualTo("@username")
    }

    @Test
    fun `names are hidden when correspondent names are off`() {
        val addressesOnly = ReaderRecipientFormatter("me", showCorrespondentNames = false)
        assertThat(addressesOnly.displayName(alice)).isEqualTo("alice@example.org")
    }

    @Test
    fun `own identity comes first as me and is not repeated`() {
        val result = extract(to = listOf(alice, me), cc = listOf(bob))

        assertThat(result.recipientNames).isEqualTo(listOf("me", "Alice", "bob@example.org"))
        assertThat(result.numberOfRecipients).isEqualTo(3)
        assertThat(result.summary()).isEqualTo("me, Alice, bob@example.org")
    }

    @Test
    fun `list is truncated and the remainder is counted`() {
        val others = listOf(ReaderAddress("c@example.org"), ReaderAddress("d@example.org"))
        val result = extract(to = listOf(alice, bob) + others, max = 2)

        assertThat(result.recipientNames).isEqualTo(listOf("Alice", "bob@example.org"))
        assertThat(result.summary()).isEqualTo("Alice, bob@example.org, +2")
    }

    @Test
    fun `identity takes one of the display slots`() {
        val result = extract(to = listOf(alice, bob), cc = listOf(me), max = 2)

        assertThat(result.recipientNames).isEqualTo(listOf("me", "Alice"))
        assertThat(result.summary()).isEqualTo("me, Alice, +1")
    }

    @Test
    fun `no recipients gives an empty summary`() {
        assertThat(extract().summary()).isEqualTo("")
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
