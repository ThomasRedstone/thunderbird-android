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
        onNodeWithText("Filter folders").performTextInput("arch")
        onNodeWithText("Work").assertDoesNotExist()
        onNodeWithText("Archive").assertExists()
    }

    @Test
    fun `inline rows mark the selected folder`() = runComposeTest {
        setContent { ThunderbirdBoltTheme { ChooseFolderRows(folders, {}, selectedId = "Work") } }
        onNodeWithText("Selected: Work").assertExists()
        onNodeWithText("Archive").assertExists()
    }
}
