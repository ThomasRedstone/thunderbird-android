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
}
