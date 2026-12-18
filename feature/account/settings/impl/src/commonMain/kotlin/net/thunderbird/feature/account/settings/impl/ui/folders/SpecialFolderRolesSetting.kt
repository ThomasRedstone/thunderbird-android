package net.thunderbird.feature.account.settings.impl.ui.folders

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import net.thunderbird.core.ui.setting.Setting
import net.thunderbird.core.ui.setting.SettingValue
import net.thunderbird.feature.account.settings.impl.resources.SettingsStrings
import net.thunderbird.feature.account.settings.resources.Res
import net.thunderbird.feature.account.settings.resources.account_settings_folder_role_archive
import net.thunderbird.feature.account.settings.resources.account_settings_folder_role_automatic
import net.thunderbird.feature.account.settings.resources.account_settings_folder_role_drafts
import net.thunderbird.feature.account.settings.resources.account_settings_folder_role_none
import net.thunderbird.feature.account.settings.resources.account_settings_folder_role_sent
import net.thunderbird.feature.account.settings.resources.account_settings_folder_role_spam
import net.thunderbird.feature.account.settings.resources.account_settings_folder_role_trash
import net.thunderbird.feature.mail.folder.FolderType
import org.jetbrains.compose.resources.StringResource

/** A folder a special folder role can point at. [id] is the folder's server id. */
data class RoleFolder(val id: String, val name: String)

/**
 * Where one special folder role currently points: [chosen] is the user's choice (`null` while the role follows
 * Thunderbird's automatic selection) and [automatic] is the folder that selection picks.
 */
data class FolderRoleState(val chosen: String?, val automatic: String?)

/** What the user picked for a role in [SpecialFolderRolesSetting.choice]; a `null` [folder] means automatic. */
data class FolderRoleChoice(val type: FolderType, val folder: String?)

/**
 * Thunderbird's special folder settings (archive, drafts, sent, spam and trash folders) for platforms that store the
 * roles themselves. Each role is a select with an "Automatic (name)" entry, the account's folders and, as on
 * Android, "None".
 *
 * Option ids are folder server ids; [AUTOMATIC] and [NONE] are reserved ids that no server folder is expected to use.
 */
class SpecialFolderRolesSetting internal constructor(private val resources: SettingsStrings) {
    /** One select per role in Thunderbird's order, showing [roles] against the account's [folders]. */
    fun settings(folders: List<RoleFolder>, roles: Map<FolderType, FolderRoleState>): ImmutableList<Setting> =
        TYPES.map { type -> setting(type, folders, roles[type] ?: FolderRoleState(null, null)) }.toImmutableList()

    private fun setting(type: FolderType, folders: List<RoleFolder>, state: FolderRoleState): SettingValue.Select {
        val names = folders.associate { it.id to it.name }
        val automatic = option(AUTOMATIC) {
            resources.stringResource(
                Res.string.account_settings_folder_role_automatic,
                state.automatic?.let { names[it] ?: it } ?: resources.stringResource(NONE_LABEL),
            )
        }
        val none = option(NONE) { resources.stringResource(NONE_LABEL) }
        val options = listOf(automatic) + folders.map { folder -> option(folder.id) { folder.name } } + none
        val selected = when {
            state.chosen == null -> automatic
            else -> options.firstOrNull { it.id == state.chosen } ?: automatic
        }
        return SettingValue.Select(
            id = idOf(type),
            title = { resources.stringResource(label(type)) },
            displayValueAsSecondaryText = true,
            value = selected,
            options = options.toImmutableList(),
        )
    }

    /** The role and folder picked in [setting], or `null` when [setting] is not one of the role selects. */
    fun choice(setting: SettingValue<*>): FolderRoleChoice? {
        val select = setting as? SettingValue.Select
        val type = TYPES.firstOrNull { idOf(it) == select?.id }
        return if (select == null ||
            type == null
        ) {
            null
        } else {
            FolderRoleChoice(type, select.value.id.takeUnless { it == AUTOMATIC })
        }
    }

    private fun option(id: String, title: () -> String) = SettingValue.Select.SelectOption(id, title)

    companion object {
        /** The roles Thunderbird lets the user choose a folder for, in its order. */
        val TYPES: List<FolderType> =
            listOf(FolderType.ARCHIVE, FolderType.DRAFTS, FolderType.SENT, FolderType.SPAM, FolderType.TRASH)

        /** The option that follows Thunderbird's automatic selection. */
        const val AUTOMATIC: String = "\u0000automatic"

        /** The option that leaves the role without a folder. */
        const val NONE: String = "\u0000none"

        private val NONE_LABEL = Res.string.account_settings_folder_role_none

        fun idOf(type: FolderType): String = "folder_role_${type.name.lowercase()}"

        private fun label(type: FolderType): StringResource = when (type) {
            FolderType.ARCHIVE -> Res.string.account_settings_folder_role_archive
            FolderType.DRAFTS -> Res.string.account_settings_folder_role_drafts
            FolderType.SENT -> Res.string.account_settings_folder_role_sent
            FolderType.SPAM -> Res.string.account_settings_folder_role_spam
            FolderType.TRASH -> Res.string.account_settings_folder_role_trash
            else -> error("$type is not a role with a folder setting")
        }
    }
}
