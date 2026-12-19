package net.thunderbird.feature.mail.message.composer.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import java.util.Locale
import kotlinx.coroutines.runBlocking
import net.thunderbird.feature.mail.message.composer.ui.resources.Res
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_from
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_remove
import org.jetbrains.compose.resources.getString
import org.junit.After
import org.junit.Test

class ComposerTranslationsTest {
    private val original = Locale.getDefault()

    @After
    fun restoreLocale() = Locale.setDefault(original)

    @Test
    fun `English is the default`() = runBlocking {
        Locale.setDefault(Locale.ENGLISH)
        assertThat(getString(Res.string.composer_remove)).isEqualTo("Remove")
    }

    @Test
    fun `Thunderbird's German translation is used when the locale is German`() = runBlocking {
        Locale.setDefault(Locale.GERMAN)
        assertThat(getString(Res.string.composer_remove)).isEqualTo("Entfernen")
    }

    @Test
    fun `the From label is Thunderbird's recipient_from string`() = runBlocking {
        Locale.setDefault(Locale.GERMAN)
        assertThat(getString(Res.string.composer_from)).isEqualTo("Von")
    }
}
