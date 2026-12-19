package net.thunderbird.feature.settings.general

import assertk.assertThat
import assertk.assertions.isEqualTo
import java.util.Locale
import kotlinx.coroutines.runBlocking
import net.thunderbird.feature.settings.general.resources.Res
import net.thunderbird.feature.settings.general.resources.general_settings_swipe_action_delete
import org.jetbrains.compose.resources.getString
import org.junit.After
import org.junit.Test

class GeneralSettingsTranslationsTest {
    private val original = Locale.getDefault()

    @After
    fun restoreLocale() = Locale.setDefault(original)

    @Test
    fun `English is the default`() = runBlocking {
        Locale.setDefault(Locale.ENGLISH)
        assertThat(getString(Res.string.general_settings_swipe_action_delete)).isEqualTo("Delete")
    }

    @Test
    fun `Thunderbird's German translation is used when the locale is German`() = runBlocking {
        Locale.setDefault(Locale.GERMAN)
        assertThat(getString(Res.string.general_settings_swipe_action_delete)).isEqualTo("Löschen")
    }
}
