package net.thunderbird.components.ui.bolt.atom

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlin.test.Test
import kotlinx.collections.immutable.persistentListOf
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.setContentWithTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness

class DropdownMenuBoxTest : ComposeUiTestHarness() {

    @Test
    fun `menu items are buttons labelled with their text`() = runComposeTest {
        var picked: String? = null
        setContentWithTheme {
            var expanded by remember { mutableStateOf(true) }
            DropdownMenuBox(
                expanded = expanded,
                onExpandedChange = { expanded = it },
                options = persistentListOf("Select all", "Sync folder"),
                onItemSelected = {
                    picked = it
                    expanded = false
                },
            ) {
                TextBodyLarge("anchor")
            }
        }

        onNodeWithText("Sync folder")
            .assert(hasAnyAncestor(isPopup()) and hasClickAction())
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .performClick()
        waitForIdle()

        assertThat(picked).isEqualTo("Sync folder")
    }

    @Test
    fun `an option can be shown disabled`() = runComposeTest {
        setContentWithTheme {
            DropdownMenuBox(
                expanded = true,
                onExpandedChange = {},
                options = persistentListOf("Delete", "Sync folder"),
                onItemSelected = {},
                optionEnabled = { it != "Delete" },
            ) {
                TextBodyLarge("anchor")
            }
        }

        onNodeWithText("Delete").assertIsNotEnabled()
        onNodeWithText("Sync folder").assertIsEnabled()
    }
}
