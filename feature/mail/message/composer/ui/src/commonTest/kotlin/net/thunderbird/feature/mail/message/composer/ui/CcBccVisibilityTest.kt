@file:Suppress("FunctionNaming")

package net.thunderbird.feature.mail.message.composer.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import kotlin.test.Test

class CcBccVisibilityTest {
    @Test
    fun `new message hides both rows`() {
        val visibility = CcBccVisibility().reconciled("", "")

        assertThat(visibility.any).isFalse()
    }

    @Test
    fun `reply with cc shows only the cc row`() {
        val visibility = CcBccVisibility().reconciled("a@example.org", " ")

        assertThat(visibility).isEqualTo(CcBccVisibility(cc = true, bcc = false))
    }

    @Test
    fun `expanding shows both and emptying a row does not hide it again`() {
        val visibility = CcBccVisibility().expanded().reconciled("", "")

        assertThat(visibility.cc && visibility.bcc).isTrue()
    }
}
