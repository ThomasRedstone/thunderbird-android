package net.thunderbird.feature.mail.message.composer.response

import kotlin.test.Test
import kotlin.test.assertEquals

class SubjectStripperTest {
    @Test
    fun `plain subject is unchanged`() = assertEquals("Hello world", SubjectStripper.strip("Hello world"))

    @Test
    fun `strips repeated response markers`() = assertEquals("Hello", SubjectStripper.strip("Re: RE: Fwd: Hello"))

    @Test
    fun `strips localized markers`() {
        assertEquals("Hallo", SubjectStripper.strip("AW: Hallo"))
        assertEquals("Salut", SubjectStripper.strip("Réf. : Salut"))
        assertEquals("Hi", SubjectStripper.strip("Re[2]: Hi"))
    }

    @Test
    fun `keeps a leading mailing list tag`() {
        assertEquals("[foo] Re: blah", SubjectStripper.strip("[foo] Re: blah"))
        assertEquals("[foo] blah", SubjectStripper.strip("Re: [foo] Re: [foo] blah"))
    }

    @Test
    fun `does not strip markers inside the subject`() =
        assertEquals("About Re: things", SubjectStripper.strip("About Re: things"))

    @Test
    fun trims() = assertEquals("Hello", SubjectStripper.strip("Re:  Hello  "))
}
