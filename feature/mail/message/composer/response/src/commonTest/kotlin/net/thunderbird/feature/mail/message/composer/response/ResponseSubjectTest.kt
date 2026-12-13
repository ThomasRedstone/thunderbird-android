package net.thunderbird.feature.mail.message.composer.response

import kotlin.test.Test
import kotlin.test.assertEquals

class ResponseSubjectTest {
    @Test
    fun `reply adds prefix`() = assertEquals("Re: Hello", ResponseSubject.reply("Hello"))

    @Test
    fun `reply keeps an existing prefix in any case`() {
        assertEquals("RE: Hello", ResponseSubject.reply("RE: Hello"))
        assertEquals("re: Hello", ResponseSubject.reply("re: Hello"))
    }

    @Test
    fun `reply replaces German Aw prefix`() {
        assertEquals("Re: Hallo", ResponseSubject.reply("AW: Hallo"))
        assertEquals("Re: Hallo", ResponseSubject.reply("aw:Hallo"))
    }

    @Test
    fun `reply to null subject is empty`() = assertEquals("", ResponseSubject.reply(null))

    @Test
    fun `reply to empty subject`() = assertEquals("Re: ", ResponseSubject.reply(""))

    @Test
    fun `forward adds prefix once`() {
        assertEquals("Fwd: Hello", ResponseSubject.forward("Hello"))
        assertEquals("FWD: Hello", ResponseSubject.forward("FWD: Hello"))
        assertEquals("", ResponseSubject.forward(null))
    }

    @Test
    fun `forward does not treat Re as forwarded`() = assertEquals("Fwd: Re: Hi", ResponseSubject.forward("Re: Hi"))
}
