package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import org.junit.Test

class MailtoLinkTest {
    private fun seed(link: String) = checkNotNull(parseMailto(link))

    @Test
    fun `a bare address is the recipient`() {
        assertThat(seed("mailto:alice@example.test").to).isEqualTo("alice@example.test")
    }

    @Test
    fun `fields are filled from the query`() {
        val parsed = seed(
            "mailto:a@example.test?cc=b@example.test&bcc=c@example.test&subject=Hello%20there&body=Line1%0D%0ALine2",
        )
        assertThat(parsed.to).isEqualTo("a@example.test")
        assertThat(parsed.cc).isEqualTo("b@example.test")
        assertThat(parsed.bcc).isEqualTo("c@example.test")
        assertThat(parsed.subject).isEqualTo("Hello there")
        assertThat(parsed.body).isEqualTo("Line1\nLine2")
    }

    @Test
    fun `recipients come before to parameters and repeated parameters accumulate`() {
        val parsed =
            seed("mailto:a@example.test?to=b@example.test&TO=c@example.test&Cc=d@example.test&cc=e@example.test")
        assertThat(parsed.to).isEqualTo("a@example.test, b@example.test, c@example.test")
        assertThat(parsed.cc).isEqualTo("d@example.test, e@example.test")
    }

    @Test
    fun `scheme is case insensitive and a recipient is optional`() {
        val parsed = seed("MAILTO:?subject=Hi&to=a@example.test")
        assertThat(parsed.to).isEqualTo("a@example.test")
        assertThat(parsed.subject).isEqualTo("Hi")
    }

    @Test
    fun `plus is a space in values but literal in the recipient`() {
        val parsed = seed("mailto:a+tag@example.test?subject=a+b")
        assertThat(parsed.to).isEqualTo("a+tag@example.test")
        assertThat(parsed.subject).isEqualTo("a b")
    }

    @Test
    fun `first subject and body win`() {
        val parsed = seed("mailto:a@example.test?subject=one&subject=two&body=x&body=y")
        assertThat(parsed.subject).isEqualTo("one")
        assertThat(parsed.body).isEqualTo("x")
    }

    @Test
    fun `an unparseable address list is dropped, not the whole link`() {
        val parsed = seed("mailto:a@example.test?cc=%22broken&subject=Hi")
        assertThat(parsed.cc).isEqualTo("")
        assertThat(parsed.subject).isEqualTo("Hi")
    }

    @Test
    fun `line breaks cannot get into the subject`() {
        assertThat(
            seed("mailto:a@example.test?subject=a%0D%0ABcc:x@example.test").subject.contains('\n'),
        ).isEqualTo(false)
    }

    @Test
    fun `in-reply-to is kept when valid and ignored when not`() {
        assertThat(seed("mailto:a@example.test?in-reply-to=%3Cid%40example.test%3E").inReplyTo)
            .isEqualTo("<id@example.test>")
        assertThat(seed("mailto:a@example.test?in-reply-to=%3Cbroken").inReplyTo).isEqualTo("")
    }

    @Test
    fun `fragment is ignored`() {
        assertThat(seed("mailto:a@example.test#frag").to).isEqualTo("a@example.test")
    }

    @Test
    fun `other schemes and oversize links are refused`() {
        assertThat(parseMailto("https://example.test")).isNull()
        assertThat(parseMailto("mail-demo://inbox/x")).isNull()
        assertThat(parseMailto("mailto:a@example.test?body=" + "x".repeat(100_001))).isNull()
        assertThat(parseMailto("mailto:a@example.test")).isNotNull()
    }
}
