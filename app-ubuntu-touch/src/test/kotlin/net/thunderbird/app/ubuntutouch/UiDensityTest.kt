package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import org.junit.Test

class UiDensityTest {
    private val testSubject = UiDensity

    @Test
    fun `the Fairphone 4 gets Android's density, not Lomiri's grid unit over 8`() {
        val density = testSubject.select(mapOf("GRID_UNIT_PX" to "21"), true, 1080, 2340)

        assertThat(density).isEqualTo(2.5f)
    }

    @Test
    fun `the Fairphone 4 in landscape gets the same density`() {
        val density = testSubject.select(mapOf("GRID_UNIT_PX" to "21"), true, 2340, 1080)

        assertThat(density).isEqualTo(2.5f)
    }

    @Test
    fun `an unknown panel follows Lomiri's grid unit`() {
        val density = testSubject.select(mapOf("GRID_UNIT_PX" to "18"), true, 1080, 2220)

        assertThat(density).isEqualTo(2.25f)
    }

    @Test
    fun `the Fairphone 4's panel at another grid unit is not taken for the Fairphone 4`() {
        val density = testSubject.select(mapOf("GRID_UNIT_PX" to "24"), true, 1080, 2340)

        assertThat(density).isEqualTo(3f)
    }

    @Test
    fun `without a grid unit the fallback is used`() {
        val density = testSubject.select(emptyMap(), true, 720, 1440)

        assertThat(density).isEqualTo(UiDensity.FALLBACK_DENSITY)
    }

    @Test
    fun `an unusable grid unit falls back`() {
        listOf("0", "-3", "abc", "", "200").forEach { gridUnit ->
            val density = testSubject.select(mapOf("GRID_UNIT_PX" to gridUnit), true, 720, 1440)

            assertThat(density, name = "GRID_UNIT_PX=$gridUnit").isEqualTo(UiDensity.FALLBACK_DENSITY)
        }
    }

    @Test
    fun `an unknown screen size falls back on the grid unit`() {
        val density = testSubject.select(mapOf("GRID_UNIT_PX" to "21"), true, null, null)

        assertThat(density).isEqualTo(2.625f)
    }

    @Test
    fun `a PC keeps its own density`() {
        val density = testSubject.select(mapOf("GRID_UNIT_PX" to "21"), false, 1080, 2340)

        assertThat(density).isNull()
    }

    @Test
    fun `MAIL_UI_DENSITY overrides on the phone and on a PC`() {
        val environment = mapOf("MAIL_UI_DENSITY" to " 2.75 ", "GRID_UNIT_PX" to "21")

        assertThat(testSubject.select(environment, true, 1080, 2340)).isEqualTo(2.75f)
        assertThat(testSubject.select(environment, false, 1920, 1080)).isEqualTo(2.75f)
    }

    @Test
    fun `an unusable MAIL_UI_DENSITY is ignored`() {
        listOf("0", "0.2", "9", "NaN", "Infinity", "two").forEach { value ->
            val environment = mapOf("MAIL_UI_DENSITY" to value, "GRID_UNIT_PX" to "21")

            assertThat(testSubject.select(environment, true, 1080, 2340), name = value).isEqualTo(2.5f)
            assertThat(testSubject.select(environment, false, 1080, 2340), name = value).isNull()
        }
    }
}
