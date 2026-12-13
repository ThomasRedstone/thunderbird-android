package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SystemThemeTest {
    @get:Rule
    val home = TemporaryFolder()

    private fun theme(contents: String) {
        File(home.root, ".config/lomiri-ui-toolkit").apply { mkdirs() }.resolve("theme.ini").writeText(contents)
    }

    @Test
    fun `Lomiri dark and light themes are read from theme ini`() {
        theme("[General]\ntheme=Lomiri.Components.Themes.SuruDark\n")
        assertThat(systemPrefersDark(isUbuntuTouch = true, environment = emptyMap(), home = home.root)).isEqualTo(true)
        theme("[General]\ntheme=Lomiri.Components.Themes.Ambiance\n")
        assertThat(systemPrefersDark(isUbuntuTouch = true, environment = emptyMap(), home = home.root)).isEqualTo(false)
    }

    @Test
    fun `no theme file leaves the choice to the toolkit default`() {
        assertThat(lomiriPrefersDark(home.root)).isNull()
        theme("[General]\n")
        assertThat(lomiriPrefersDark(home.root)).isNull()
    }

    @Test
    fun `MAIL_THEME overrides the system, and a PC does not read the Lomiri file`() {
        theme("[General]\ntheme=Lomiri.Components.Themes.SuruDark\n")
        assertThat(systemPrefersDark(true, mapOf("MAIL_THEME" to "light"), home.root)!!).isFalse()
        assertThat(systemPrefersDark(false, mapOf("MAIL_THEME" to "dark"), home.root)!!).isTrue()
        assertThat(systemPrefersDark(false, emptyMap(), home.root)).isNull()
    }
}
