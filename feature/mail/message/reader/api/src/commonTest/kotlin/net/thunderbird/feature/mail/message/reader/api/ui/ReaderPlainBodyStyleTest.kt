package net.thunderbird.feature.mail.message.reader.api.ui

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlin.test.Test

class ReaderPlainBodyStyleTest {
    // Bolt's bodyLarge: 16sp on a 24sp line with 0.5sp tracking, which made the UT body airier than Android's.
    private val bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp,
        fontWeight = FontWeight.Normal,
    )

    @Test
    fun `plain body uses the WebView default size with normal tracking and line height`() {
        val style = readerPlainBodyStyle(bodyLarge)

        assertThat(style.fontSize).isEqualTo(16.sp)
        assertThat(style.letterSpacing).isEqualTo(0.sp)
        assertThat(style.lineHeight).isEqualTo(TextUnit.Unspecified)
    }

    @Test
    fun `plain body keeps the rest of the base style`() {
        assertThat(readerPlainBodyStyle(bodyLarge).fontWeight).isEqualTo(FontWeight.Normal)
    }
}
