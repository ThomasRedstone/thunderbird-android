package net.thunderbird.feature.mail.message.composer.response

import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlin.test.Test

class ResponseSubjectTest {
    @Test
    fun `reply adds prefix`() = assertThat(ResponseSubject.reply("Hello")).isEqualTo("Re: Hello")

    @Test
    fun `reply keeps an existing prefix in any case`() {
        assertThat(ResponseSubject.reply("RE: Hello")).isEqualTo("RE: Hello")
        assertThat(ResponseSubject.reply("re: Hello")).isEqualTo("re: Hello")
    }

    @Test
    fun `reply replaces German Aw prefix`() {
        assertThat(ResponseSubject.reply("AW: Hallo")).isEqualTo("Re: Hallo")
        assertThat(ResponseSubject.reply("aw:Hallo")).isEqualTo("Re: Hallo")
    }

    @Test
    fun `reply to null subject is empty`() = assertThat(ResponseSubject.reply(null)).isEqualTo("")

    @Test
    fun `reply to empty subject`() = assertThat(ResponseSubject.reply("")).isEqualTo("Re: ")

    @Test
    fun `forward adds prefix once`() {
        assertThat(ResponseSubject.forward("Hello")).isEqualTo("Fwd: Hello")
        assertThat(ResponseSubject.forward("FWD: Hello")).isEqualTo("FWD: Hello")
        assertThat(ResponseSubject.forward(null)).isEqualTo("")
    }

    @Test
    fun `forward does not treat Re as forwarded`() =
        assertThat(ResponseSubject.forward("Re: Hi")).isEqualTo("Fwd: Re: Hi")
}
