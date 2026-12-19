package net.thunderbird.feature.mail.message.composer.response

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlin.test.Test
import net.thunderbird.core.android.account.Identity

class IdentityEditingTest {
    private val a = Identity(name = "A", email = "a@example.org")
    private val b = Identity(name = "B", email = "b@example.org")
    private val c = Identity(name = "C", email = "c@example.org")

    @Test
    fun makeDefaultMovesTheIdentityToTheFront() {
        assertThat(IdentityList.makeDefault(listOf(a, b, c), 2)).isEqualTo(listOf(c, a, b))
        assertThat(IdentityList.makeDefault(listOf(a, b, c), 0)).isEqualTo(listOf(a, b, c))
    }

    @Test
    fun movingStopsAtTheEnds() {
        assertThat(IdentityList.moveUp(listOf(a, b, c), 1)).isEqualTo(listOf(b, a, c))
        assertThat(IdentityList.moveUp(listOf(a, b, c), 0)).isEqualTo(listOf(a, b, c))
        assertThat(IdentityList.moveDown(listOf(a, b, c), 1)).isEqualTo(listOf(a, c, b))
        assertThat(IdentityList.moveDown(listOf(a, b, c), 2)).isEqualTo(listOf(a, b, c))
    }

    @Test
    fun theLastIdentityCannotBeRemoved() {
        assertThat(IdentityList.remove(listOf(a, b), 0)).isEqualTo(listOf(b))
        assertThat(IdentityList.remove(listOf(a), 0)).isEqualTo(listOf(a))
    }

    @Test
    fun saveReplacesOrAppends() {
        assertThat(IdentityList.save(listOf(a, b), 1, c)).isEqualTo(listOf(a, c))
        assertThat(IdentityList.save(listOf(a, b), -1, c)).isEqualTo(listOf(a, b, c))
    }

    @Test
    fun validatorRefusesBadAddressesAndReplyTo() {
        val testSubject = IdentityInputValidator()
        assertThat(testSubject.validate("a@example.org", "")).isNull()
        assertThat(testSubject.validate("a@example.org", "Team <t@example.org>, u@example.org")).isNull()
        assertThat(testSubject.validate("not an address", "")).isEqualTo(IdentityInputError.INVALID_EMAIL)
        assertThat(testSubject.validate("a@example.org", "nope")).isEqualTo(IdentityInputError.INVALID_REPLY_TO)
    }

    @Test
    fun addressesComeFromTheIdentity() {
        val identity = Identity(name = "Ann", email = "ann@example.org", replyTo = "Team <t@example.org>")
        assertThat(identity.fromAddress().toEncodedString()).isEqualTo("Ann <ann@example.org>")
        assertThat(identity.replyToAddresses().single().address).isEqualTo("t@example.org")
        assertThat(Identity(email = "x@example.org").replyToAddresses().toList()).isEmpty()
    }

    @Test
    fun signatureIsAppendedOnlyWhenUsedAndNotTwice() {
        val identity = Identity(email = "a@example.org", signature = "Ann\r\nTeam", signatureUse = true)
        assertThat(IdentitySignature.appendTo("Hello", identity)).isEqualTo("Hello\n\n-- \nAnn\nTeam")
        assertThat(IdentitySignature.appendTo("", identity)).isEqualTo("\n\n-- \nAnn\nTeam")
        assertThat(IdentitySignature.appendTo("Hello\n\n-- \nAnn\nTeam", identity)).isEqualTo("Hello\n\n-- \nAnn\nTeam")
        assertThat(IdentitySignature.appendTo("Hello", identity.copy(signatureUse = false))).isEqualTo("Hello")
        assertThat(IdentitySignature.appendTo("Hello", identity.copy(signature = " "))).isEqualTo("Hello")
    }

    @Test
    fun signatureCanGoBetweenTheReplyAndTheQuote() {
        val identity = Identity(email = "a@example.org", signature = "Ann", signatureUse = true)
        val body = "Thanks\n\nOn Monday, Bob wrote:\n> Hi\n"
        val quoteStart = body.indexOf("On Monday")
        assertThat(IdentitySignature.insertBeforeQuote(body, identity, quoteStart))
            .isEqualTo("Thanks\n\n-- \nAnn\n\nOn Monday, Bob wrote:\n> Hi\n")
        assertThat(IdentitySignature.insertBeforeQuote("\n\nQ\n> x", identity, 2)).isEqualTo("\n\n-- \nAnn\n\nQ\n> x")
        assertThat(IdentitySignature.insertBeforeQuote(body, identity.copy(signatureUse = false), quoteStart))
            .isEqualTo(body)
    }
}
