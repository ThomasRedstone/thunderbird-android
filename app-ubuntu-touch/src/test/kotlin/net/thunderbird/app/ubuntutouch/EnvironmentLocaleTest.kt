package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import java.util.Locale
import org.junit.Test

class EnvironmentLocaleTest {
    @Test
    fun `LANGUAGE takes precedence over LANG and uses its first entry`() {
        val variables = mapOf("LANGUAGE" to "de_DE:en", "LANG" to "en_US.UTF-8")
        assertThat(environmentLocale(variables)).isEqualTo(Locale.of("de", "DE"))
    }

    @Test
    fun `falls back to LANG and strips encoding and modifier`() {
        assertThat(environmentLocale(mapOf("LANG" to "fr_FR.UTF-8@euro"))).isEqualTo(Locale.of("fr", "FR"))
    }

    @Test
    fun `accepts a bare language`() {
        assertThat(environmentLocale(mapOf("LANGUAGE" to "es"))).isEqualTo(Locale.of("es"))
    }

    @Test
    fun `skips C and POSIX entries`() {
        assertThat(environmentLocale(mapOf("LANGUAGE" to "C:pt_BR", "LANG" to "C"))).isEqualTo(Locale.of("pt", "BR"))
    }

    @Test
    fun `returns null when nothing usable is set`() {
        assertThat(environmentLocale(mapOf("LANG" to "C"))).isNull()
        assertThat(environmentLocale(emptyMap())).isNull()
    }

    @Test
    fun `dates follow LC_TIME over LANG, and LC_ALL over both`() {
        assertThat(environmentFormatLocale(mapOf("LANG" to "en_US.UTF-8", "LC_TIME" to "en_GB.UTF-8")))
            .isEqualTo(Locale.UK)
        assertThat(environmentFormatLocale(mapOf("LC_ALL" to "de_DE.UTF-8", "LC_TIME" to "en_GB.UTF-8")))
            .isEqualTo(Locale.GERMANY)
        assertThat(environmentFormatLocale(mapOf("LANG" to "en_GB.UTF-8"))).isEqualTo(Locale.UK)
    }

    @Test
    fun `LANGUAGE does not choose the date locale`() {
        assertThat(environmentFormatLocale(mapOf("LANGUAGE" to "de", "LANG" to "en_GB.UTF-8"))).isEqualTo(Locale.UK)
        assertThat(environmentFormatLocale(mapOf("LANGUAGE" to "de"))).isNull()
    }

    @Test
    fun `applying sets messages from LANG and dates from LC_TIME`() {
        val display = Locale.getDefault(Locale.Category.DISPLAY)
        val format = Locale.getDefault(Locale.Category.FORMAT)
        val default = Locale.getDefault()
        try {
            applyEnvironmentLocale(mapOf("LANG" to "en_US.UTF-8", "LC_TIME" to "en_GB.UTF-8"))
            assertThat(Locale.getDefault(Locale.Category.DISPLAY)).isEqualTo(Locale.US)
            assertThat(Locale.getDefault(Locale.Category.FORMAT)).isEqualTo(Locale.UK)
        } finally {
            Locale.setDefault(default)
            Locale.setDefault(Locale.Category.DISPLAY, display)
            Locale.setDefault(Locale.Category.FORMAT, format)
        }
    }
}
