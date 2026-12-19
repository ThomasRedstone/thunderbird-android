package net.thunderbird.feature.mail.folder.picker.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.atom.text.TextTitleLarge
import net.thunderbird.components.ui.bolt.atom.textfield.TextFieldOutlined
import net.thunderbird.components.ui.bolt.molecule.input.CheckboxInput
import net.thunderbird.feature.mail.folder.picker.ChooseFolderList
import net.thunderbird.feature.mail.folder.picker.FolderChoice
import net.thunderbird.feature.mail.folder.picker.resources.Res
import net.thunderbird.feature.mail.folder.picker.resources.choose_folder_cancel
import net.thunderbird.feature.mail.folder.picker.resources.choose_folder_empty
import net.thunderbird.feature.mail.folder.picker.resources.choose_folder_filter
import net.thunderbird.feature.mail.folder.picker.resources.choose_folder_not_ready
import net.thunderbird.feature.mail.folder.picker.resources.choose_folder_recent
import net.thunderbird.feature.mail.folder.picker.resources.choose_folder_selected
import net.thunderbird.feature.mail.folder.picker.resources.choose_folder_show_hidden
import org.jetbrains.compose.resources.stringResource

public const val CHOOSE_FOLDER_TEST_TAG: String = "ChooseFolderPicker"

/** The words the picker shows; a host passes translations. */
public data class ChooseFolderLabels(
    val filter: String = "Filter folders",
    val cancel: String = "Cancel",
    val empty: String = "No folder can take this message.",
    val notReady: String = "sync first",
    val selected: String = "Selected: ",
    val showHidden: String = "Show hidden folders",
    val recent: String = "Recent folders",
)

/** The picker's words in the user's language: Thunderbird's translations where it has the same string. */
@Composable
public fun chooseFolderLabels(): ChooseFolderLabels = ChooseFolderLabels(
    filter = stringResource(Res.string.choose_folder_filter),
    cancel = stringResource(Res.string.choose_folder_cancel),
    empty = stringResource(Res.string.choose_folder_empty),
    notReady = stringResource(Res.string.choose_folder_not_ready),
    selected = stringResource(Res.string.choose_folder_selected),
    showHidden = stringResource(Res.string.choose_folder_show_hidden),
    recent = stringResource(Res.string.choose_folder_recent),
)

/**
 * The shared folder picker: a title, a filter box, and one row per folder in [folders], hiding the folders
 * the user hid until "Show hidden folders" is ticked (offered only when there are any). A folder that is not ready
 * is listed disabled so it can be seen but never chosen. [folders] should already be passed through
 * [ChooseFolderList.visible].
 */
@Composable
public fun <Id : Any> ChooseFolderScreen(
    title: String,
    folders: ImmutableList<FolderChoice<Id>>,
    onChoose: (FolderChoice<Id>) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    labels: ChooseFolderLabels = chooseFolderLabels(),
) {
    var query by remember { mutableStateOf("") }
    var showHidden by remember { mutableStateOf(false) }
    val shown = ChooseFolderList.filter(ChooseFolderList.withHidden(folders, showHidden), query).toImmutableList()
    Column(
        modifier.fillMaxSize().padding(16.dp).testTag(CHOOSE_FOLDER_TEST_TAG),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextTitleLarge(title)
        TextFieldOutlined(query, { query = it }, Modifier.fillMaxWidth(), label = labels.filter)
        if (ChooseFolderList.hasHidden(folders)) CheckboxInput(labels.showHidden, showHidden, { showHidden = it })
        if (shown.isEmpty()) TextBodyLarge(labels.empty)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(shown, key = { it.id }) { folder -> FolderRow(folder, null, labels, true, false, onChoose) }
        }
        ButtonText(labels.cancel, onCancel)
    }
}

/**
 * The same filter box and rows without a title, scrolling or cancel, for a screen that already scrolls. [selectedId]
 * marks the row chosen so far; [enabled] false disables every row; [chooseUnready] lets a folder that is not
 * ready be picked (it stays labelled). [recentIds] are the folders chosen last, newest first: they are listed first
 * under their own heading while the filter box is empty, and left out of the rest of the list.
 */
@Composable
public fun <Id : Any> ChooseFolderRows(
    folders: ImmutableList<FolderChoice<Id>>,
    onChoose: (FolderChoice<Id>) -> Unit,
    modifier: Modifier = Modifier,
    selectedId: Id? = null,
    enabled: Boolean = true,
    chooseUnready: Boolean = false,
    labels: ChooseFolderLabels = chooseFolderLabels(),
    recentIds: ImmutableList<Id> = persistentListOf(),
) {
    var query by remember { mutableStateOf("") }
    var showHidden by remember { mutableStateOf(false) }
    val listed = ChooseFolderList.withHidden(folders, showHidden, selectedId)
    val recent = if (query.isEmpty()) ChooseFolderList.recent(listed, recentIds) else emptyList()
    val shown = ChooseFolderList.filter(listed.filter { it !in recent }, query).toImmutableList()
    Column(modifier.testTag(CHOOSE_FOLDER_TEST_TAG), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TextFieldOutlined(query, { query = it }, Modifier.fillMaxWidth(), label = labels.filter)
        if (ChooseFolderList.hasHidden(folders)) CheckboxInput(labels.showHidden, showHidden, { showHidden = it })
        if (shown.isEmpty() && recent.isEmpty()) TextBodyLarge(labels.empty)
        if (recent.isNotEmpty()) {
            TextBodyLarge(labels.recent)
            recent.forEach { folder -> FolderRow(folder, selectedId, labels, enabled, chooseUnready, onChoose) }
        }
        shown.forEach { folder -> FolderRow(folder, selectedId, labels, enabled, chooseUnready, onChoose) }
    }
}

@Composable
private fun <Id : Any> FolderRow(
    folder: FolderChoice<Id>,
    selectedId: Id?,
    labels: ChooseFolderLabels,
    enabled: Boolean,
    chooseUnready: Boolean,
    onChoose: (FolderChoice<Id>) -> Unit,
) {
    val prefix = if (folder.id == selectedId) labels.selected else ""
    val suffix = if (folder.isReady) "" else " (${labels.notReady})"
    ButtonText(
        prefix + folder.displayName + suffix,
        { onChoose(folder) },
        enabled =
        enabled && (folder.isReady || chooseUnready),
    )
}
