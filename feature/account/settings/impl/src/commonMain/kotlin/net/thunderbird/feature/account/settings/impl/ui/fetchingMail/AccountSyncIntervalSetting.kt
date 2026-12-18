package net.thunderbird.feature.account.settings.impl.ui.fetchingMail

import net.thunderbird.core.ui.setting.SettingValue
import net.thunderbird.feature.account.settings.impl.resources.SettingsStrings
import net.thunderbird.feature.account.settings.resources.Res
import net.thunderbird.feature.account.settings.resources.account_settings_mail_check_frequency_label

/**
 * Thunderbird's "check for new mail" frequency setting, with the same title, options and option ids as the fetching
 * mail settings screen, for platforms that store the interval themselves.
 *
 * Option ids are the interval in minutes; `-1` means never.
 */
class AccountSyncIntervalSetting internal constructor(
    private val resources: SettingsStrings,
    private val optionsMapper: FetchingMailSettingsOptionsMapper,
) {
    /** The setting showing [minutes]; an interval Thunderbird offers no option for shows as never. */
    fun setting(minutes: Int): SettingValue.Select = SettingValue.Select(
        id = SETTING_ID,
        title = { resources.stringResource(Res.string.account_settings_mail_check_frequency_label) },
        displayValueAsSecondaryText = true,
        value = optionsMapper.folderPollFrequencyOption(minutes),
        options = optionsMapper.folderPollFrequencyOptions(),
    )

    /** The interval in minutes chosen in [setting], or `null` when [setting] is not the sync interval setting. */
    fun minutes(setting: SettingValue<*>): Int? =
        (setting as? SettingValue.Select)?.takeIf { it.id == SETTING_ID }?.value?.id?.toIntOrNull()

    companion object {
        const val SETTING_ID: String = FetchingMailSettingsId.FOLDER_POLL_FREQUENCY
    }
}
