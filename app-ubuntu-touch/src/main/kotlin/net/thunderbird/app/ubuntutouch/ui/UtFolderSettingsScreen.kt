@file:Suppress("MatchingDeclarationName") // FolderSettingsSources sits beside the pages that use it.

package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.thunderbird.app.ubuntutouch.settings.UtFolderSettings
import net.thunderbird.core.ui.setting.Setting
import net.thunderbird.core.ui.setting.SettingDecoration
import net.thunderbird.core.ui.setting.SettingValue
import net.thunderbird.core.ui.setting.SettingViewProvider
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.settings.impl.ui.folders.FolderDisplayFlags
import net.thunderbird.feature.account.settings.impl.ui.folders.FolderDisplaySettings
import net.thunderbird.feature.account.settings.impl.ui.folders.FolderRoleState
import net.thunderbird.feature.account.settings.impl.ui.folders.RoleFolder
import net.thunderbird.feature.account.settings.impl.ui.folders.SpecialFolderRolesSetting
import net.thunderbird.feature.mail.folder.FolderType

/** What the folder settings pages need: the shared Thunderbird setting builders and the UT storage behind them. */
internal class FolderSettingsSources(
    val storage: UtFolderSettings,
    val roles: SpecialFolderRolesSetting,
    val display: FolderDisplaySettings,
)

private class LoadedFolders(val folders: List<RoleFolder>, val roles: Map<FolderType, FolderRoleState>)

/**
 * The account's folders page: Thunderbird's special folder roles, then every folder, each opening its own settings.
 */
@Composable
internal fun UtFoldersPage(
    title: String,
    account: AccountId,
    sources: FolderSettingsSources,
    provider: SettingViewProvider,
    onOpenFolder: (RoleFolder) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    val loaded by produceState<LoadedFolders?>(null, account, version) {
        value = withContext(Dispatchers.IO) {
            LoadedFolders(sources.storage.folders(account), sources.storage.roleStates(account))
        }
    }
    val current = loaded
    provider.SettingView(
        title = title,
        settings = foldersSettings(current, sources, onOpenFolder),
        onSettingValueChange = { setting ->
            sources.roles.choice(setting)?.let { choice ->
                scope.launch(Dispatchers.IO) {
                    // A folder that vanished since the page loaded is refused; the reload shows what is stored.
                    runCatching { sources.storage.setRole(account, choice.type, choice.folder) }
                    version++
                }
            }
        },
        onBack = onBack,
        modifier = modifier,
    )
}

private fun foldersSettings(
    loaded: LoadedFolders?,
    sources: FolderSettingsSources,
    onOpenFolder: (RoleFolder) -> Unit,
): ImmutableList<Setting> {
    if (loaded == null) return persistentListOf()
    return buildList<Setting> {
        addAll(sources.roles.settings(loaded.folders, loaded.roles))
        add(SettingDecoration.SectionDivider("folders_divider"))
        add(SettingDecoration.SectionHeader("folders_header", { "Folders" }))
        loaded.folders.forEach { folder ->
            add(
                SettingValue.ActionText(
                    id = "folder_${folder.id}",
                    title = { folder.name },
                    value = "",
                    onClick = { onOpenFolder(folder) },
                ),
            )
        }
    }.toImmutableList()
}

/** One folder's settings: whether it is listed in the top group, shown, and synced. */
@Composable
internal fun UtFolderPage(
    account: AccountId,
    folder: RoleFolder,
    sources: FolderSettingsSources,
    provider: SettingViewProvider,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val stored by produceState<FolderDisplayFlags?>(null, account, folder.id) {
        value = withContext(Dispatchers.IO) { sources.storage.flags(account)[folder.id] }
    }
    var edited by remember(stored) { mutableStateOf(stored) }
    val flags = edited
    provider.SettingView(
        title = folder.name,
        settings = flags?.let { sources.display.settings(it) } ?: persistentListOf(),
        onSettingValueChange = { setting ->
            val before = edited ?: return@SettingView
            val after = sources.display.apply(before, setting)
            if (after != before) {
                edited = after
                scope.launch(Dispatchers.IO) { runCatching { sources.storage.setFlags(account, folder.id, after) } }
            }
        },
        onBack = onBack,
        modifier = modifier,
    )
}
