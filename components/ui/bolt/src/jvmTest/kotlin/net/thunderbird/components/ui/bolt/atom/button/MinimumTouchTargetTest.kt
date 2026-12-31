package net.thunderbird.components.ui.bolt.atom.button

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isEqualTo
import net.thunderbird.components.ui.bolt.atom.icon.Icons
import net.thunderbird.components.ui.bolt.setContentWithTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import net.thunderbird.components.ui.testing.ComposeUiTestScope
import org.junit.Test

/**
 * Compose Desktop sends AWT input as mouse pointers, which Compose never extends to the 48 dp a touch would get. These
 * tests tap with a mouse 2 dp inside the 48 dp slot Material reserves, outside a plain 40 dp button.
 */
@OptIn(ExperimentalTestApi::class)
class MinimumTouchTargetTest : ComposeUiTestHarness() {

    @Test
    fun `text button takes a tap near the top of its 48 dp slot`() = runComposeTest {
        var clicks = 0
        tapNearTopOfSlot { ButtonText(text = "Sync folder", onClick = { clicks++ }) }

        assertThat(clicks).isEqualTo(1)
    }

    @Test
    fun `icon button takes a tap near the top of its 48 dp slot`() = runComposeTest {
        var clicks = 0
        tapNearTopOfSlot { ButtonIcon(onClick = { clicks++ }, imageVector = Icons.Outlined.Add) }

        assertThat(clicks).isEqualTo(1)
    }

    private fun ComposeUiTestScope.tapNearTopOfSlot(button: @Composable () -> Unit) {
        setContentWithTheme {
            Box(Modifier.testTag(SLOT)) { button() }
        }
        onNodeWithTag(SLOT)
            .assertHeightIsEqualTo(48.dp)
            .performMouseInput { click(Offset(centerX, 2.dp.toPx())) }
        waitForIdle()
    }

    private companion object {
        const val SLOT = "slot"
    }
}
