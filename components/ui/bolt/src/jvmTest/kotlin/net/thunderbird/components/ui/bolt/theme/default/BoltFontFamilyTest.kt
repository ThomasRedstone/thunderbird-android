package net.thunderbird.components.ui.bolt.theme.default

import androidx.compose.ui.text.font.FontListFontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.ResourceFont
import assertk.all
import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.prop
import kotlin.test.Test
import org.jetbrains.skia.Data
import org.jetbrains.skia.FontMgr

class BoltFontFamilyTest {
    private val testSubject = defaultTypography

    @Test
    fun `every style of the default typography uses the bundled family`() {
        val styles = with(testSubject) {
            listOf(
                displayLarge, displayMedium, displaySmall, headlineLarge, headlineMedium, headlineSmall,
                titleLarge, titleMedium, titleSmall, bodyLarge, bodyMedium, bodySmall,
                labelLarge, labelMedium, labelSmall,
            )
        }

        styles.forEachIndexed { index, style ->
            assertThat(style.fontFamily, name = "style $index").isEqualTo(boltFontFamily)
        }
    }

    @Test
    fun `the bundled family is Roboto at 400, 500 and 700 from the classpath`() {
        val family = boltFontFamily

        assertThat(family).isInstanceOf<FontListFontFamily>().all {
            prop(FontListFontFamily::fonts).transform { fonts -> fonts.map { it.weight } }
                .containsExactlyInAnyOrder(FontWeight.Normal, FontWeight.Medium, FontWeight.Bold)
        }
    }

    @Test
    fun `each bundled weight loads as Roboto with that weight`() {
        val fonts = (boltFontFamily as FontListFontFamily).fonts

        fonts.forEach { font ->
            val resource = (font as ResourceFont).name
            val bytes = javaClass.classLoader.getResource(resource)?.readBytes()
            assertThat(bytes, name = resource).isNotNull()
            val typeface = FontMgr.default.makeFromData(Data.makeFromBytes(bytes!!))
            assertThat(typeface?.familyName, name = resource).isEqualTo("Roboto")
            assertThat(typeface?.fontStyle?.weight, name = resource).isEqualTo(font.weight.weight)
        }
    }

    @Test
    fun `the licence ships beside the fonts`() {
        val licence = javaClass.classLoader.getResource("$BOLT_FONT_DIR/LICENSE-Roboto.txt")?.readText()

        assertThat(licence?.contains("Apache License"), name = "LICENSE-Roboto.txt").isEqualTo(true)
    }
}
