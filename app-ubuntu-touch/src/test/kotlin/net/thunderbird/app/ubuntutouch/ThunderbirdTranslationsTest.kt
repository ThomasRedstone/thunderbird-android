package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import java.util.Locale
import kotlinx.coroutines.runBlocking
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_action_cancel
import net.thunderbird.app.ubuntutouch.resources.ut_title_accounts
import org.jetbrains.compose.resources.getString
import org.junit.After
import org.junit.Test

class ThunderbirdTranslationsTest {
    private val original = Locale.getDefault()

    @After
    fun restoreLocale() = Locale.setDefault(original)

    @Test
    fun `English is the default`() = runBlocking {
        Locale.setDefault(Locale.ENGLISH)
        assertThat(getString(Res.string.ut_action_cancel)).isEqualTo("Cancel")
    }

    @Test
    fun `Thunderbird's German translations are used when the locale is German`() = runBlocking {
        Locale.setDefault(Locale.GERMAN)
        assertThat(getString(Res.string.ut_action_cancel)).isEqualTo("Abbrechen")
        assertThat(getString(Res.string.ut_title_accounts)).isEqualTo("Konten")
    }

    @Test
    fun `locale parsed from LANGUAGE selects the translation`() = runBlocking {
        Locale.setDefault(checkNotNull(environmentLocale(mapOf("LANGUAGE" to "de_DE:en"))))
        assertThat(getString(Res.string.ut_action_cancel)).isEqualTo("Abbrechen")
    }
}
