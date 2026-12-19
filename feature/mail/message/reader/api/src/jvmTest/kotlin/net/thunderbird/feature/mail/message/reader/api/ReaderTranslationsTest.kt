package net.thunderbird.feature.mail.message.reader.api

import assertk.assertThat
import assertk.assertions.isEqualTo
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.getString
import org.junit.After
import org.junit.Test
import tfa.feature.mail.message.reader.api.generated.resources.Res
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_delete

class ReaderTranslationsTest {
    private val original = Locale.getDefault()

    @After
    fun restoreLocale() = Locale.setDefault(original)

    @Test
    fun `English is the default`() = runBlocking {
        Locale.setDefault(Locale.ENGLISH)
        assertThat(getString(Res.string.reader_menu_delete)).isEqualTo("Delete")
    }

    @Test
    fun `Thunderbird's German translation is used when the locale is German`() = runBlocking {
        Locale.setDefault(Locale.GERMAN)
        assertThat(getString(Res.string.reader_menu_delete)).isEqualTo("Löschen")
    }
}
