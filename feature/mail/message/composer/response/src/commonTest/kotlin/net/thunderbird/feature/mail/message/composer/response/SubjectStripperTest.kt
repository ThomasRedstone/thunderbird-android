package net.thunderbird.feature.mail.message.composer.response

import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlin.test.Test

class SubjectStripperTest {
    @Test
    fun `plain subject is unchanged`() = assertThat(SubjectStripper.strip("Hello world")).isEqualTo("Hello world")

    @Test
    fun `strips repeated response markers`() =
        assertThat(SubjectStripper.strip("Re: RE: Fwd: Hello")).isEqualTo("Hello")

    @Test
    fun `strips localized markers`() {
        assertThat(SubjectStripper.strip("AW: Hallo")).isEqualTo("Hallo")
        assertThat(SubjectStripper.strip("Réf. : Salut")).isEqualTo("Salut")
        assertThat(SubjectStripper.strip("Re[2]: Hi")).isEqualTo("Hi")
    }

    @Test
    fun `keeps a leading mailing list tag`() {
        assertThat(SubjectStripper.strip("[foo] Re: blah")).isEqualTo("[foo] Re: blah")
        assertThat(SubjectStripper.strip("Re: [foo] Re: [foo] blah")).isEqualTo("[foo] blah")
    }

    @Test
    fun `does not strip markers inside the subject`() =
        assertThat(SubjectStripper.strip("About Re: things")).isEqualTo("About Re: things")

    @Test
    fun trims() = assertThat(SubjectStripper.strip("Re:  Hello  ")).isEqualTo("Hello")
}
