package net.thunderbird.components.ui.bolt.organism.drawer

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlin.test.Test
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.setContentWithTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness

@OptIn(ExperimentalTestApi::class)
class ModalNavigationDrawerTest : ComposeUiTestHarness() {

    @Test
    fun `escape closes an open drawer before the content sees it, and reaches the content once it is closed`() =
        runComposeTest {
            var contentEscapes = 0
            setContentWithTheme {
                val focus = remember { FocusRequester() }
                ModalNavigationDrawer(
                    drawerContent = { ModalDrawerSheet { TextBodyLarge("Drawer item") } },
                ) { openDrawer ->
                    Column(
                        Modifier.onPreviewKeyEvent { event ->
                            if (event.key == Key.Escape && event.type == KeyEventType.KeyUp) contentEscapes++
                            event.key == Key.Escape
                        },
                    ) {
                        ButtonText(text = "Open", onClick = openDrawer)
                        Box(Modifier.size(1.dp).testTag("focus").focusRequester(focus).focusable())
                    }
                }
                LaunchedEffect(Unit) { focus.requestFocus() }
            }

            onNodeWithText("Open").performClick()
            waitForIdle()
            onNodeWithText("Drawer item").assertIsDisplayed()

            onNodeWithTag("focus").performKeyInput { pressKey(Key.Escape) }
            waitForIdle()
            onNodeWithText("Drawer item").assertIsNotDisplayed()
            assertThat(contentEscapes).isEqualTo(0)

            onNodeWithTag("focus").performKeyInput { pressKey(Key.Escape) }
            waitForIdle()
            assertThat(contentEscapes).isEqualTo(1)
        }
}
