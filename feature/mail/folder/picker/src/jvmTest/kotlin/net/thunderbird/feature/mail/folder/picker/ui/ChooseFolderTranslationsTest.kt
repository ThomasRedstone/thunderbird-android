package net.thunderbird.feature.mail.folder.picker.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import java.util.Locale
import kotlinx.coroutines.runBlocking
import net.thunderbird.feature.mail.folder.picker.resources.Res
import net.thunderbird.feature.mail.folder.picker.resources.choose_folder_cancel
import org.jetbrains.compose.resources.getString
import org.junit.After
import org.junit.Test

class ChooseFolderTranslationsTest {
    private val original = Locale.getDefault()

    @After
    fun restoreLocale() = Locale.setDefault(original)

    @Test
    fun `English is the default`() = runBlocking {
        Locale.setDefault(Locale.ENGLISH)
        assertThat(getString(Res.string.choose_folder_cancel)).isEqualTo("Cancel")
    }

    @Test
    fun `Thunderbird's German translation is used when the locale is German`() = runBlocking {
        Locale.setDefault(Locale.GERMAN)
        assertThat(getString(Res.string.choose_folder_cancel)).isEqualTo("Abbrechen")
    }
}
