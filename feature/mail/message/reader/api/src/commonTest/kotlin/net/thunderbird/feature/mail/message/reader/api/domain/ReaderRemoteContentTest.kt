package net.thunderbird.feature.mail.message.reader.api.domain

import assertk.assertThat
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import kotlin.test.Test

class ReaderRemoteContentTest {
    @Test
    fun `prompt only while pictures exist and nothing is chosen`() {
        assertThat(ReaderRemoteContent(hasRemoteImages = false).showPrompt).isFalse()
        assertThat(ReaderRemoteContent(hasRemoteImages = true).showPrompt).isTrue()
    }

    @Test
    fun `allowing loads pictures and hides the prompt`() {
        val state = ReaderRemoteContent(true).choose(allow = true)
        assertThat(state.showPrompt).isFalse()
        assertThat(state.allowImages).isTrue()
        assertThat(state.offerInViewer).isTrue()
    }

    @Test
    fun `blocking keeps them blocked and stops the viewer offering them`() {
        val state = ReaderRemoteContent(true).choose(allow = false)
        assertThat(state.showPrompt).isFalse()
        assertThat(state.allowImages).isFalse()
        assertThat(state.offerInViewer).isFalse()
    }

    @Test
    fun `undecided message leaves the viewer offer in place`() {
        assertThat(ReaderRemoteContent(true).offerInViewer).isTrue()
        assertThat(ReaderRemoteContent(false).allowImages).isFalse()
    }
}
