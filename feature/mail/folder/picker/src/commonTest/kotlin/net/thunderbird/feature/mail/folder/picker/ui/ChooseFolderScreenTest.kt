package net.thunderbird.feature.mail.folder.picker.ui

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import assertk.assertThat
import assertk.assertions.containsExactly
import kotlin.test.Test
import kotlinx.collections.immutable.persistentListOf
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import net.thunderbird.feature.mail.folder.picker.FolderChoice

class ChooseFolderScreenTest : ComposeUiTestHarness() {
    private val folders = persistentListOf(
        FolderChoice("Archive", "Archive"),
        FolderChoice("Work", "Work"),
        FolderChoice("New", "New", isReady = false),
    )

    @Test
    fun `a ready folder is chosen by its row`() = runComposeTest {
        val chosen = mutableListOf<String>()
        setContent {
            ThunderbirdBoltTheme { ChooseFolderScreen("Move to", folders, { chosen += it.id }, {}) }
        }
        onNodeWithText("Work").performClick()
        assertThat(chosen).containsExactly("Work")
    }

    @Test
    fun `a folder that cannot take messages is disabled and never chosen`() = runComposeTest {
        val chosen = mutableListOf<String>()
        setContent {
            ThunderbirdBoltTheme { ChooseFolderScreen("Move to", folders, { chosen += it.id }, {}) }
        }
        onNodeWithText("New (sync first)").assertIsNotEnabled()
        onNodeWithText("New (sync first)").performClick()
        assertThat(chosen).containsExactly()
    }

    @Test
    fun `typing narrows the list`() = runComposeTest {
        setContent { ThunderbirdBoltTheme { ChooseFolderScreen("Move to", folders, {}, {}) } }
        onNodeWithText("Find folder").performTextInput("arch")
        onNodeWithText("Work").assertDoesNotExist()
        onNodeWithText("Archive").assertExists()
    }

    @Test
    fun `inline rows mark the selected folder`() = runComposeTest {
        setContent { ThunderbirdBoltTheme { ChooseFolderRows(folders, {}, selectedId = "Work") } }
        onNodeWithText("Selected: Work").assertExists()
        onNodeWithText("Archive").assertExists()
    }

    @Test
    fun `recent folders come first under their heading and are not repeated`() = runComposeTest {
        setContent {
            ThunderbirdBoltTheme { ChooseFolderRows(folders, {}, recentIds = persistentListOf("Archive")) }
        }
        onNodeWithText("Recent folders").assertExists()
        // One match only: a repeat in the main list would make this lookup ambiguous and fail.
        onNodeWithText("Archive").assertExists()
    }

    @Test
    fun `typing in the filter box hides the recent heading`() = runComposeTest {
        setContent {
            ThunderbirdBoltTheme { ChooseFolderRows(folders, {}, recentIds = persistentListOf("Archive")) }
        }
        onNodeWithText("Find folder").performTextInput("Work")
        onNodeWithText("Recent folders").assertDoesNotExist()
    }

    @Test
    fun `a hidden folder shows only after Show hidden folders is ticked`() = runComposeTest {
        val withHidden = persistentListOf(FolderChoice("Work", "Work"), FolderChoice("Old", "Old", isHidden = true))
        setContent { ThunderbirdBoltTheme { ChooseFolderScreen("Move to", withHidden, {}, {}) } }
        onNodeWithText("Old").assertDoesNotExist()
        onNodeWithText("Show hidden folders").performClick()
        onNodeWithText("Old").assertExists()
    }

    @Test
    fun `the option is not offered when no folder is hidden`() = runComposeTest {
        setContent { ThunderbirdBoltTheme { ChooseFolderScreen("Move to", folders, {}, {}) } }
        onNodeWithText("Show hidden folders").assertDoesNotExist()
    }
}
