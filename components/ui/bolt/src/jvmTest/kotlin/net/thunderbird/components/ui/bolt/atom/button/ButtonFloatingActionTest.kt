package net.thunderbird.components.ui.bolt.atom.button

import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isEqualTo
import net.thunderbird.components.ui.bolt.atom.icon.Icons
import net.thunderbird.components.ui.bolt.setContentWithTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import org.junit.Test

class ButtonFloatingActionTest : ComposeUiTestHarness() {

    @Test
    fun `floating action button is 56 dp and takes a click`() = runComposeTest {
        var clicks = 0
        setContentWithTheme {
            ButtonFloatingAction(
                onClick = { clicks++ },
                imageVector = Icons.Outlined.Edit,
                contentDescription = "Write",
            )
        }

        onNodeWithContentDescription("Write")
            .assertWidthIsEqualTo(56.dp)
            .assertHeightIsEqualTo(56.dp)
            .performClick()
        waitForIdle()

        assertThat(clicks).isEqualTo(1)
    }
}
