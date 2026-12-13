package app.k9mail.feature.account.setup.ui.specialfolders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.k9mail.feature.account.common.ui.item.defaultItemPadding
import app.k9mail.feature.account.setup.resources.Res
import app.k9mail.feature.account.setup.resources.account_setup_special_folders_archive_folder_label
import app.k9mail.feature.account.setup.resources.account_setup_special_folders_drafts_folder_label
import app.k9mail.feature.account.setup.resources.account_setup_special_folders_form_description
import app.k9mail.feature.account.setup.resources.account_setup_special_folders_form_description_automatic
import app.k9mail.feature.account.setup.resources.account_setup_special_folders_sent_folder_label
import app.k9mail.feature.account.setup.resources.account_setup_special_folders_spam_folder_label
import app.k9mail.feature.account.setup.resources.account_setup_special_folders_trash_folder_label
import app.k9mail.feature.account.setup.ui.specialfolders.SpecialFoldersContract.FormEvent
import app.k9mail.feature.account.setup.ui.specialfolders.SpecialFoldersContract.FormState
import kotlinx.collections.immutable.toImmutableList
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.atom.text.TextBodySmall
import net.thunderbird.components.ui.bolt.molecule.input.SelectInput
import net.thunderbird.components.ui.bolt.theme.BoltTheme
import org.jetbrains.compose.resources.stringResource

@Suppress("LongMethod")
@Composable
fun SpecialFoldersFormContent(
    state: FormState,
    onEvent: (FormEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val archiveLabels = (state.archiveSpecialFolderOptions + state.selectedArchiveSpecialFolderOption)
        .associateWith { it.toResourceString() }
    val draftsLabels = (state.draftsSpecialFolderOptions + state.selectedDraftsSpecialFolderOption)
        .associateWith { it.toResourceString() }
    val sentLabels = (state.sentSpecialFolderOptions + state.selectedSentSpecialFolderOption)
        .associateWith { it.toResourceString() }
    val spamLabels = (state.spamSpecialFolderOptions + state.selectedSpamSpecialFolderOption)
        .associateWith { it.toResourceString() }
    val trashLabels = (state.trashSpecialFolderOptions + state.selectedTrashSpecialFolderOption)
        .associateWith { it.toResourceString() }

    LazyColumn(
        modifier = Modifier
            .imePadding()
            .then(modifier),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(BoltTheme.spacings.double),
    ) {
        item {
            Spacer(modifier = Modifier.requiredHeight(BoltTheme.sizes.smaller))
        }

        item {
            TextBodyLarge(
                text = stringResource(Res.string.account_setup_special_folders_form_description),
                modifier = Modifier.padding(defaultItemPadding()),
            )
        }

        item {
            SelectInput(
                options = state.archiveSpecialFolderOptions.toImmutableList(),
                selectedOption = state.selectedArchiveSpecialFolderOption,
                onOptionChange = { onEvent(FormEvent.ArchiveFolderChanged(it)) },
                optionToStringTransformation = { archiveLabels.getValue(it) },
                label = stringResource(Res.string.account_setup_special_folders_archive_folder_label),
                contentPadding = defaultItemPadding(),
            )
        }

        item {
            SelectInput(
                options = state.draftsSpecialFolderOptions.toImmutableList(),
                selectedOption = state.selectedDraftsSpecialFolderOption,
                onOptionChange = { onEvent(FormEvent.DraftsFolderChanged(it)) },
                optionToStringTransformation = { draftsLabels.getValue(it) },
                label = stringResource(Res.string.account_setup_special_folders_drafts_folder_label),
                contentPadding = defaultItemPadding(),
            )
        }

        item {
            SelectInput(
                options = state.sentSpecialFolderOptions.toImmutableList(),
                selectedOption = state.selectedSentSpecialFolderOption,
                onOptionChange = { onEvent(FormEvent.SentFolderChanged(it)) },
                optionToStringTransformation = { sentLabels.getValue(it) },
                label = stringResource(Res.string.account_setup_special_folders_sent_folder_label),
                contentPadding = defaultItemPadding(),
            )
        }

        item {
            SelectInput(
                options = state.spamSpecialFolderOptions.toImmutableList(),
                selectedOption = state.selectedSpamSpecialFolderOption,
                onOptionChange = { onEvent(FormEvent.SpamFolderChanged(it)) },
                optionToStringTransformation = { spamLabels.getValue(it) },
                label = stringResource(Res.string.account_setup_special_folders_spam_folder_label),
                contentPadding = defaultItemPadding(),
            )
        }

        item {
            SelectInput(
                options = state.trashSpecialFolderOptions.toImmutableList(),
                selectedOption = state.selectedTrashSpecialFolderOption,
                onOptionChange = { onEvent(FormEvent.TrashFolderChanged(it)) },
                optionToStringTransformation = { trashLabels.getValue(it) },
                label = stringResource(Res.string.account_setup_special_folders_trash_folder_label),
                contentPadding = defaultItemPadding(),
            )
        }

        item {
            TextBodySmall(
                text = stringResource(Res.string.account_setup_special_folders_form_description_automatic),
                modifier = Modifier.padding(defaultItemPadding()),
            )
        }
    }
}
