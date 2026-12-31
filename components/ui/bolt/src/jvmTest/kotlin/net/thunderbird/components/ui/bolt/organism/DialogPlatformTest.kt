package net.thunderbird.components.ui.bolt.organism

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isEqualTo
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import org.junit.Test

/**
 * Thunderbird for Android shows its confirmation dialogs 362.4 dp wide on a 432 dp wide phone, on surfaceContainerHigh.
 * Compose Desktop's own default width is 320 dp for any window that narrow, which wrapped one-line titles. These tests
 * show the dialogs in a phone-sized window at density 1, so pixels are dp.
 */
@OptIn(ExperimentalTestApi::class)
class DialogPlatformTest {

    @Test
    fun `android dialog width on a portrait phone`() {
        assertThat(androidDialogWidth(windowWidth = 432.dp, windowHeight = 936.dp)).isEqualTo(362.4.dp)
    }

    @Test
    fun `android dialog width in landscape stays within material limits`() {
        assertThat(androidDialogWidth(windowWidth = 936.dp, windowHeight = 432.dp)).isEqualTo(560.dp)
        assertThat(androidDialogWidth(windowWidth = 300.dp, windowHeight = 600.dp)).isEqualTo(280.dp)
    }

    @Test
    fun `basic dialog is as wide as android's on a phone`() = onPhone {
        BasicDialog(
            headlineText = "Confirm mark all as read",
            supportingText = "Do you want to mark all messages as read?",
            onDismissRequest = {},
            content = null,
            buttons = { ButtonText(text = "Yes", onClick = {}) },
            modifier = Modifier.testTag(DIALOG),
        )
    }.let { shown ->
        // 362.4 dp at density 1 rounds to 362 px.
        assertThat(shown.width).isEqualTo(362)
    }

    @Test
    fun `basic dialog container is surfaceContainerHigh`() = onPhone {
        BasicDialog(
            headlineText = "Confirm mark all as read",
            onDismissRequest = {},
            content = null,
            buttons = { ButtonText(text = "Yes", onClick = {}) },
            modifier = Modifier.testTag(DIALOG),
        )
    }.let { shown ->
        assertThat(shown.container).isEqualTo(DARK_SURFACE_CONTAINER_HIGH)
    }

    @Test
    fun `alert dialog is as wide as android's on a phone`() = onPhone {
        AlertDialog(
            title = "Discard local changes?",
            text = "Short.",
            confirmText = "Discard",
            dismissText = "Cancel",
            onConfirmClick = {},
            onDismissRequest = {},
            modifier = Modifier.testTag(DIALOG),
        )
    }.let { shown ->
        // 362.4 dp at density 1 rounds to 362 px.
        assertThat(shown.width).isEqualTo(362)
    }

    private class PhoneDialog(val width: Int, val container: Color)

    private fun onPhone(dialog: @Composable () -> Unit): PhoneDialog {
        var result: PhoneDialog? = null
        runDesktopComposeUiTest(width = PHONE_WIDTH, height = PHONE_HEIGHT) {
            setContent { ThunderbirdBoltTheme(darkTheme = true) { dialog() } }
            val node = onNodeWithTag(DIALOG)
            val image = node.captureToImage()
            val pixels = image.toPixelMap()
            // Inside the rounded shape, left of the 24 dp content padding.
            result = PhoneDialog(
                width = node.fetchSemanticsNode().size.width,
                container = pixels[EDGE_SAMPLE, image.height / 2],
            )
        }
        return checkNotNull(result)
    }

    private companion object {
        const val DIALOG = "dialog"
        const val PHONE_WIDTH = 432
        const val PHONE_HEIGHT = 936
        const val EDGE_SAMPLE = 10
        val DARK_SURFACE_CONTAINER_HIGH = Color(0xFF2A2A2B)
    }
}
