package net.thunderbird.feature.mail.message.reader.api.domain

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import kotlin.test.Test

class ReaderHeaderTest {
    private val groups = listOf(ReaderRecipientGroup(ReaderRecipientKind.To, listOf("me", "Alice")))

    @Test
    fun `toggle expands only when there is more to show`() {
        val plain = ReaderHeaderState(senderName = "a@b.org")
        assertThat(plain.toggled().expanded).isFalse()

        val rich = ReaderHeaderState(senderName = "Bob", recipientGroups = groups)
        assertThat(rich.toggled().expanded).isTrue()
        assertThat(rich.toggled().toggled().expanded).isFalse()
    }

    @Test
    fun `address shows under a name but not under itself`() {
        assertThat(ReaderHeaderState("Bob", "bob@x.org").showSenderAddress).isTrue()
        assertThat(ReaderHeaderState("bob@x.org", "BOB@x.org").showSenderAddress).isFalse()
        assertThat(ReaderHeaderState("Bob").showSenderAddress).isFalse()
    }

    @Test
    fun `contact letter follows the Android extractor`() {
        assertThat(contactLetter(null, "c@d.com")).isEqualTo("C")
        assertThat(contactLetter("abcd", "a@b.com")).isEqualTo("A")
        assertThat(contactLetter("Łatynka", "a@b.com")).isEqualTo("Ł")
        assertThat(contactLetter("千里之行", "a@b.com")).isEqualTo("千")
        assertThat(contactLetter("à", "a@b.com")).isEqualTo("À")
        assertThat(contactLetter(" -a", "a@b.com")).isEqualTo("A")
        assertThat(contactLetter("😀", "a@b.com")).isEqualTo("?")
    }

    @Test
    fun `chip shows only for a real crypto status`() {
        assertThat(ReaderHeaderState("x").showCryptoChip).isFalse()
        assertThat(ReaderHeaderState("x", cryptoStatus = ReaderCryptoStatus.ENCRYPTED_SIGN_VERIFIED).showCryptoChip)
            .isTrue()
        assertThat(ReaderCryptoStatus.ENCRYPTED_SIGN_VERIFIED.hasAssociatedKey()).isTrue()
        assertThat(ReaderCryptoStatus.ENCRYPTED_UNSIGNED.hasAssociatedKey()).isFalse()
        assertThat(ReaderCryptoStatus.UNENCRYPTED_SIGN_UNKNOWN.isUnknownKey).isTrue()
    }
}
