package net.thunderbird.feature.account.settings.impl.ui.folders

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import net.thunderbird.core.ui.setting.Setting
import net.thunderbird.core.ui.setting.SettingValue
import net.thunderbird.feature.account.settings.impl.resources.SettingsStrings
import net.thunderbird.feature.account.settings.resources.Res
import net.thunderbird.feature.account.settings.resources.account_settings_folder_in_top_group_label
import net.thunderbird.feature.account.settings.resources.account_settings_folder_sync_label
import net.thunderbird.feature.account.settings.resources.account_settings_folder_visible_label

/** The per folder settings Thunderbird keeps for every folder: where it is listed, whether it shows, and syncs. */
data class FolderDisplayFlags(val isInTopGroup: Boolean, val isVisible: Boolean, val isSyncEnabled: Boolean)

/**
 * Thunderbird's folder settings screen rows (show in top group, show folder, enable sync) for platforms that keep the
 * flags in Thunderbird's message store. Push and notifications are left out: the platform has neither.
 */
class FolderDisplaySettings internal constructor(private val resources: SettingsStrings) {
    fun settings(flags: FolderDisplayFlags): ImmutableList<Setting> = persistentListOf(
        SettingValue.Switch(
            id = IN_TOP_GROUP,
            title = { resources.stringResource(Res.string.account_settings_folder_in_top_group_label) },
            value = flags.isInTopGroup,
        ),
        SettingValue.Switch(
            id = VISIBLE,
            title = { resources.stringResource(Res.string.account_settings_folder_visible_label) },
            value = flags.isVisible,
        ),
        SettingValue.Switch(
            id = SYNC,
            title = { resources.stringResource(Res.string.account_settings_folder_sync_label) },
            value = flags.isSyncEnabled,
        ),
    )

    /** [flags] with the change [setting] makes; unchanged when [setting] is not one of the folder rows. */
    fun apply(flags: FolderDisplayFlags, setting: SettingValue<*>): FolderDisplayFlags {
        val on = (setting as? SettingValue.Switch)?.value ?: return flags
        return when (setting.id) {
            IN_TOP_GROUP -> flags.copy(isInTopGroup = on)
            VISIBLE -> flags.copy(isVisible = on)
            SYNC -> flags.copy(isSyncEnabled = on)
            else -> flags
        }
    }

    companion object {
        const val IN_TOP_GROUP: String = "folder_in_top_group"
        const val VISIBLE: String = "folder_visible"
        const val SYNC: String = "folder_sync"
    }
}
