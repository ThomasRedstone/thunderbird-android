package net.thunderbird.feature.settings.general

import kotlinx.collections.immutable.toImmutableList
import net.thunderbird.core.preference.interaction.PostRemoveNavigation
import net.thunderbird.core.ui.setting.Setting
import net.thunderbird.core.ui.setting.SettingDecoration
import net.thunderbird.core.ui.setting.SettingValue
import net.thunderbird.core.ui.setting.Settings
import net.thunderbird.feature.settings.general.resources.Res
import net.thunderbird.feature.settings.general.resources.accountlist_preferences
import net.thunderbird.feature.settings.general.resources.animation_setting_follow_system
import net.thunderbird.feature.settings.general.resources.animation_setting_off
import net.thunderbird.feature.settings.general.resources.animation_setting_on
import net.thunderbird.feature.settings.general.resources.animations_title
import net.thunderbird.feature.settings.general.resources.archive_action
import net.thunderbird.feature.settings.general.resources.copy_action
import net.thunderbird.feature.settings.general.resources.delete_action
import net.thunderbird.feature.settings.general.resources.display_preferences
import net.thunderbird.feature.settings.general.resources.expand_folders
import net.thunderbird.feature.settings.general.resources.general_settings_left_swipe_title
import net.thunderbird.feature.settings.general.resources.general_settings_message_list_date_time_format_contextual
import net.thunderbird.feature.settings.general.resources.general_settings_message_list_date_time_format_full
import net.thunderbird.feature.settings.general.resources.general_settings_message_list_date_time_format_iso
import net.thunderbird.feature.settings.general.resources.general_settings_message_list_date_time_format_title
import net.thunderbird.feature.settings.general.resources.general_settings_message_list_density_title
import net.thunderbird.feature.settings.general.resources.general_settings_post_remove_action_return_to_list
import net.thunderbird.feature.settings.general.resources.general_settings_post_remove_action_show_next_message
import net.thunderbird.feature.settings.general.resources.general_settings_post_remove_action_show_previous_message
import net.thunderbird.feature.settings.general.resources.general_settings_post_remove_action_title
import net.thunderbird.feature.settings.general.resources.general_settings_preview_lines_0
import net.thunderbird.feature.settings.general.resources.general_settings_preview_lines_1
import net.thunderbird.feature.settings.general.resources.general_settings_preview_lines_2
import net.thunderbird.feature.settings.general.resources.general_settings_preview_lines_3
import net.thunderbird.feature.settings.general.resources.general_settings_preview_lines_4
import net.thunderbird.feature.settings.general.resources.general_settings_preview_lines_5
import net.thunderbird.feature.settings.general.resources.general_settings_preview_lines_6
import net.thunderbird.feature.settings.general.resources.general_settings_right_swipe_title
import net.thunderbird.feature.settings.general.resources.general_settings_swipe_action_archive
import net.thunderbird.feature.settings.general.resources.general_settings_swipe_action_delete
import net.thunderbird.feature.settings.general.resources.general_settings_swipe_action_move
import net.thunderbird.feature.settings.general.resources.general_settings_swipe_action_none
import net.thunderbird.feature.settings.general.resources.general_settings_swipe_action_spam
import net.thunderbird.feature.settings.general.resources.general_settings_swipe_action_toggle_read
import net.thunderbird.feature.settings.general.resources.general_settings_swipe_action_toggle_selection
import net.thunderbird.feature.settings.general.resources.general_settings_swipe_action_toggle_star
import net.thunderbird.feature.settings.general.resources.general_settings_swipe_actions_title
import net.thunderbird.feature.settings.general.resources.general_settings_ui_density_compact
import net.thunderbird.feature.settings.general.resources.general_settings_ui_density_default
import net.thunderbird.feature.settings.general.resources.general_settings_ui_density_relaxed
import net.thunderbird.feature.settings.general.resources.global_settings_background_as_unread_indicator_label
import net.thunderbird.feature.settings.general.resources.global_settings_colorize_missing_contact_pictures_label
import net.thunderbird.feature.settings.general.resources.global_settings_confirm_action_delete
import net.thunderbird.feature.settings.general.resources.global_settings_confirm_action_delete_notif
import net.thunderbird.feature.settings.general.resources.global_settings_confirm_action_delete_starred
import net.thunderbird.feature.settings.general.resources.global_settings_confirm_action_spam
import net.thunderbird.feature.settings.general.resources.global_settings_confirm_actions_title
import net.thunderbird.feature.settings.general.resources.global_settings_confirm_menu_discard
import net.thunderbird.feature.settings.general.resources.global_settings_confirm_menu_mark_all_read
import net.thunderbird.feature.settings.general.resources.global_settings_flag_label
import net.thunderbird.feature.settings.general.resources.global_settings_lock_screen_notification_visibility_app_name
import net.thunderbird.feature.settings.general.resources.global_settings_lock_screen_notification_visibility_everything
import net.thunderbird.feature.settings.general.resources.global_settings_lock_screen_notification_visibility_message_count
import net.thunderbird.feature.settings.general.resources.global_settings_lock_screen_notification_visibility_nothing
import net.thunderbird.feature.settings.general.resources.global_settings_lock_screen_notification_visibility_senders
import net.thunderbird.feature.settings.general.resources.global_settings_lock_screen_notification_visibility_title
import net.thunderbird.feature.settings.general.resources.global_settings_messageview_autofit_width_label
import net.thunderbird.feature.settings.general.resources.global_settings_messageview_fixedwidth_label
import net.thunderbird.feature.settings.general.resources.global_settings_messageview_visible_refile_actions_title
import net.thunderbird.feature.settings.general.resources.global_settings_preview_lines_label
import net.thunderbird.feature.settings.general.resources.global_settings_privacy_hide_timezone
import net.thunderbird.feature.settings.general.resources.global_settings_privacy_hide_useragent
import net.thunderbird.feature.settings.general.resources.global_settings_sender_above_subject_label
import net.thunderbird.feature.settings.general.resources.global_settings_show_contact_name_label
import net.thunderbird.feature.settings.general.resources.global_settings_show_contact_picture_label
import net.thunderbird.feature.settings.general.resources.global_settings_show_correspondent_names_label
import net.thunderbird.feature.settings.general.resources.global_settings_threaded_view_label
import net.thunderbird.feature.settings.general.resources.interaction_preferences
import net.thunderbird.feature.settings.general.resources.messagelist_preferences
import net.thunderbird.feature.settings.general.resources.messageview_preferences
import net.thunderbird.feature.settings.general.resources.move_action
import net.thunderbird.feature.settings.general.resources.navigation_drawer_preferences
import net.thunderbird.feature.settings.general.resources.notifications_title
import net.thunderbird.feature.settings.general.resources.privacy_preferences
import net.thunderbird.feature.settings.general.resources.quiet_time
import net.thunderbird.feature.settings.general.resources.quiet_time_ends
import net.thunderbird.feature.settings.general.resources.quiet_time_notification
import net.thunderbird.feature.settings.general.resources.quiet_time_starts
import net.thunderbird.feature.settings.general.resources.setting_theme_dark
import net.thunderbird.feature.settings.general.resources.setting_theme_follow_system
import net.thunderbird.feature.settings.general.resources.setting_theme_light
import net.thunderbird.feature.settings.general.resources.settings_theme_label
import net.thunderbird.feature.settings.general.resources.show_starred_count_title
import net.thunderbird.feature.settings.general.resources.show_unified_inbox_title
import net.thunderbird.feature.settings.general.resources.spam_action
import net.thunderbird.feature.settings.general.resources.time_of_day_invalid
import org.jetbrains.compose.resources.StringResource

/** Id prefix of the per-action switches that stand in for the multi-select `confirm_actions` preference. */
private const val CONFIRM_ACTION_ID_PREFIX = "confirm_actions/"

/** Id prefix of the per-action switches that stand in for the multi-select `messageview_visible_refile_actions`. */
private const val REFILE_ACTION_ID_PREFIX = "messageview_visible_refile_actions/"

/** The key to list in `visibleKeys` to show the confirmation switch for [action] (a `ConfirmAction` value). */
fun confirmActionKey(action: String): String = CONFIRM_ACTION_ID_PREFIX + action

/** The key to list in `visibleKeys` to show the visibility switch for [action] (a `RefileAction` value). */
fun refileActionKey(action: String): String = REFILE_ACTION_ID_PREFIX + action

private val TIME_OF_DAY = Regex("""([01]?\d|2[0-3]):[0-5]\d""")

private fun isTimeOfDay(text: String) = TIME_OF_DAY.matches(text)

private class Choice(val value: String, val label: StringResource)

private sealed interface Row {
    /** Preference keys this row stands for; the row is shown only when all of them are visible. */
    val keys: List<String>

    fun isVisible(visibleKeys: Set<String>?): Boolean = visibleKeys == null || visibleKeys.containsAll(keys)
}

private class SwitchRow(val key: String, val title: StringResource) : Row {
    override val keys = listOf(key)
}

private class SelectRow(val key: String, val title: StringResource, val choices: List<Choice>) : Row {
    override val keys = listOf(key)
}

/** A time of day as `H:MM` or `HH:MM` text, like Thunderbird's Quiet Time start and end. */
private class TimeRow(val key: String, val title: StringResource) : Row {
    override val keys = listOf(key)
}

/** One of Thunderbird's multi-select preferences ([setKey]), shown as one switch per action. */
private class SetRow(val setKey: String, val idPrefix: String, val choices: List<Choice>) : Row {
    override val keys = choices.map { idPrefix + it.value }
    override fun isVisible(visibleKeys: Set<String>?) = visibleKeys == null || keys.any { it in visibleKeys }
}

private class Section(val id: String, val title: StringResource, val rows: List<Row>)

/**
 * Thunderbird's general settings (`general_settings.xml`) as [Setting]s, in Thunderbird's sections, order and wording.
 *
 * Reads and writes go through [GeneralSettingsPreferenceMapping], the same mapping the Android settings screen uses,
 * so both platforms store the same keys the same way.
 *
 * @param string Resolves a string resource to text. Titles are lambdas, so this is called when a row is drawn.
 */
class GeneralSettingsDefinitions(
    private val mapping: GeneralSettingsPreferenceMapping,
    private val string: (StringResource) -> String,
) {
    /**
     * Builds the settings screen content.
     *
     * @param visibleKeys The preference keys the host can honour, or `null` for all of them. Rows whose key is not
     * in the set are left out, and so are sections left without rows.
     */
    fun settings(visibleKeys: Set<String>? = null): Settings {
        val result = mutableListOf<Setting>()
        for (section in SECTIONS) {
            val rows = section.rows.filter { row -> row.isVisible(visibleKeys) }
            if (rows.isEmpty()) continue
            if (result.isNotEmpty()) result += SettingDecoration.SectionDivider(id = "divider/${section.id}")
            result += SettingDecoration.SectionHeader(id = "header/${section.id}", title = { string(section.title) })
            rows.forEach { row -> result += settingsFor(row, visibleKeys) }
        }
        return result.toImmutableList()
    }

    /**
     * Stores a changed [setting] built by [settings].
     *
     * @return `false` when [setting] is not one of ours, so the host can handle it.
     */
    fun apply(setting: SettingValue<*>): Boolean = when {
        setting is SettingValue.Switch && setting.id.startsWith(CONFIRM_ACTION_ID_PREFIX) ->
            applyToSet(
                GeneralSettingKeys.CONFIRM_ACTIONS,
                setting.id.removePrefix(CONFIRM_ACTION_ID_PREFIX),
                setting.value,
            )

        setting is SettingValue.Switch && setting.id.startsWith(REFILE_ACTION_ID_PREFIX) -> applyToSet(
            GeneralSettingKeys.MESSAGE_VIEW_VISIBLE_REFILE_ACTIONS,
            setting.id.removePrefix(REFILE_ACTION_ID_PREFIX),
            setting.value,
        )

        setting is SettingValue.Switch -> mapping.putBoolean(setting.id, setting.value)

        setting is SettingValue.Select -> mapping.putString(setting.id, setting.value.id)

        // Never stores a time Thunderbird could not read back.
        setting is SettingValue.Text -> isTimeOfDay(setting.value) && mapping.putString(setting.id, setting.value)

        else -> false
    }

    private fun applyToSet(setKey: String, action: String, enabled: Boolean): Boolean {
        val current = mapping.getStringSet(setKey) ?: return false
        val updated = if (enabled) current + action else current - action
        return mapping.putStringSet(setKey, updated)
    }

    private fun settingsFor(row: Row, visibleKeys: Set<String>?): List<Setting> = when (row) {
        is SwitchRow -> listOf(
            SettingValue.Switch(
                id = row.key,
                title = { string(row.title) },
                value = mapping.getBoolean(row.key) ?: false,
            ),
        )

        is SelectRow -> listOf(select(row))

        is TimeRow -> listOf(time(row))

        is SetRow -> setSwitches(row, visibleKeys)
    }

    private fun time(row: TimeRow): Setting = SettingValue.Text(
        id = row.key,
        title = { string(row.title) },
        value = mapping.getString(row.key).orEmpty(),
        validate = { text -> if (isTimeOfDay(text.trim())) null else string(Res.string.time_of_day_invalid) },
        transform = { it.trim() },
    )

    private fun select(row: SelectRow): Setting {
        val options = row.choices.map { choice ->
            SettingValue.Select.SelectOption(id = choice.value, title = { string(choice.label) })
        }
        val current = mapping.getString(row.key)
        return SettingValue.Select(
            id = row.key,
            title = { string(row.title) },
            displayValueAsSecondaryText = true,
            value = options.firstOrNull { it.id == current } ?: options.first(),
            options = options.toImmutableList(),
        )
    }

    private fun setSwitches(row: SetRow, visibleKeys: Set<String>?): List<Setting> {
        val enabled = mapping.getStringSet(row.setKey).orEmpty()
        return row.choices.filter { visibleKeys == null || row.idPrefix + it.value in visibleKeys }.map { choice ->
            SettingValue.Switch(
                id = row.idPrefix + choice.value,
                title = { string(choice.label) },
                value = choice.value in enabled,
            )
        }
    }

    private companion object {
        val SWIPE_CHOICES: List<Choice> = listOf(
            Choice("none", Res.string.general_settings_swipe_action_none),
            Choice("toggle_selection", Res.string.general_settings_swipe_action_toggle_selection),
            Choice("toggle_read", Res.string.general_settings_swipe_action_toggle_read),
            Choice("toggle_star", Res.string.general_settings_swipe_action_toggle_star),
            Choice("archive", Res.string.general_settings_swipe_action_archive),
            Choice("delete", Res.string.general_settings_swipe_action_delete),
            Choice("spam", Res.string.general_settings_swipe_action_spam),
            Choice("move", Res.string.general_settings_swipe_action_move),
        )

        val SECTIONS: List<Section> = listOf(
            Section(
                id = "display",
                title = Res.string.display_preferences,
                rows = listOf(
                    SelectRow(
                        GeneralSettingKeys.THEME,
                        Res.string.settings_theme_label,
                        listOf(
                            Choice("light", Res.string.setting_theme_light),
                            Choice("dark", Res.string.setting_theme_dark),
                            Choice("follow_system", Res.string.setting_theme_follow_system),
                        ),
                    ),
                    SelectRow(
                        GeneralSettingKeys.ANIMATIONS,
                        Res.string.animations_title,
                        listOf(
                            Choice("ON", Res.string.animation_setting_on),
                            Choice("OFF", Res.string.animation_setting_off),
                            Choice("FOLLOW_SYSTEM", Res.string.animation_setting_follow_system),
                        ),
                    ),
                ),
            ),
            Section(
                id = "navigation_drawer",
                title = Res.string.navigation_drawer_preferences,
                rows = listOf(SwitchRow(GeneralSettingKeys.DRAWER_EXPAND_ALL_FOLDER, Res.string.expand_folders)),
            ),
            Section(
                id = "account_list",
                title = Res.string.accountlist_preferences,
                rows = listOf(
                    SwitchRow(GeneralSettingKeys.SHOW_UNIFIED_INBOX, Res.string.show_unified_inbox_title),
                    SwitchRow(GeneralSettingKeys.SHOW_STARRED_COUNT, Res.string.show_starred_count_title),
                ),
            ),
            Section(
                id = "message_list",
                title = Res.string.messagelist_preferences,
                rows = listOf(
                    SelectRow(
                        GeneralSettingKeys.MESSAGE_LIST_DENSITY,
                        Res.string.general_settings_message_list_density_title,
                        listOf(
                            Choice("Compact", Res.string.general_settings_ui_density_compact),
                            Choice("Default", Res.string.general_settings_ui_density_default),
                            Choice("Relaxed", Res.string.general_settings_ui_density_relaxed),
                        ),
                    ),
                    SelectRow(
                        GeneralSettingKeys.MESSAGE_LIST_DATE_TIME_FORMAT,
                        Res.string.general_settings_message_list_date_time_format_title,
                        listOf(
                            Choice("Contextual", Res.string.general_settings_message_list_date_time_format_contextual),
                            Choice("Full", Res.string.general_settings_message_list_date_time_format_full),
                            Choice("ISO", Res.string.general_settings_message_list_date_time_format_iso),
                        ),
                    ),
                    SelectRow(
                        GeneralSettingKeys.MESSAGE_LIST_PREVIEW_LINES,
                        Res.string.global_settings_preview_lines_label,
                        listOf(
                            Choice("0", Res.string.general_settings_preview_lines_0),
                            Choice("1", Res.string.general_settings_preview_lines_1),
                            Choice("2", Res.string.general_settings_preview_lines_2),
                            Choice("3", Res.string.general_settings_preview_lines_3),
                            Choice("4", Res.string.general_settings_preview_lines_4),
                            Choice("5", Res.string.general_settings_preview_lines_5),
                            Choice("6", Res.string.general_settings_preview_lines_6),
                        ),
                    ),
                    SwitchRow(GeneralSettingKeys.MESSAGE_LIST_STARS, Res.string.global_settings_flag_label),
                    SwitchRow(
                        GeneralSettingKeys.MESSAGE_LIST_SHOW_CORRESPONDENT_NAMES,
                        Res.string.global_settings_show_correspondent_names_label,
                    ),
                    SwitchRow(
                        GeneralSettingKeys.MESSAGE_LIST_SENDER_ABOVE_SUBJECT,
                        Res.string.global_settings_sender_above_subject_label,
                    ),
                    SwitchRow(
                        GeneralSettingKeys.MESSAGE_LIST_SHOW_CONTACT_NAME,
                        Res.string.global_settings_show_contact_name_label,
                    ),
                    SwitchRow(
                        GeneralSettingKeys.MESSAGE_LIST_SHOW_CONTACT_PICTURE,
                        Res.string.global_settings_show_contact_picture_label,
                    ),
                    SwitchRow(
                        GeneralSettingKeys.MESSAGE_LIST_COLORIZE_MISSING_CONTACT_PICTURES,
                        Res.string.global_settings_colorize_missing_contact_pictures_label,
                    ),
                    SwitchRow(
                        GeneralSettingKeys.MESSAGE_LIST_BACKGROUND_AS_UNREAD_INDICATOR,
                        Res.string.global_settings_background_as_unread_indicator_label,
                    ),
                    SwitchRow(GeneralSettingKeys.THREADED_VIEW, Res.string.global_settings_threaded_view_label),
                ),
            ),
            Section(
                id = "message_view",
                title = Res.string.messageview_preferences,
                rows = listOf(
                    SwitchRow(
                        GeneralSettingKeys.MESSAGE_VIEW_FIXED_WIDTH_FONT,
                        Res.string.global_settings_messageview_fixedwidth_label,
                    ),
                    SwitchRow(
                        GeneralSettingKeys.MESSAGE_VIEW_AUTOFIT_WIDTH,
                        Res.string.global_settings_messageview_autofit_width_label,
                    ),
                ),
            ),
            Section(
                id = "confirm_actions",
                title = Res.string.global_settings_confirm_actions_title,
                rows = listOf(
                    SetRow(
                        GeneralSettingKeys.CONFIRM_ACTIONS,
                        CONFIRM_ACTION_ID_PREFIX,
                        listOf(
                            Choice(
                                GeneralSettingKeys.ConfirmAction.DELETE,
                                Res.string.global_settings_confirm_action_delete,
                            ),
                            Choice(
                                GeneralSettingKeys.ConfirmAction.DELETE_STARRED,
                                Res.string.global_settings_confirm_action_delete_starred,
                            ),
                            Choice(
                                GeneralSettingKeys.ConfirmAction.DELETE_FROM_NOTIFICATION,
                                Res.string.global_settings_confirm_action_delete_notif,
                            ),
                            Choice(
                                GeneralSettingKeys.ConfirmAction.SPAM,
                                Res.string.global_settings_confirm_action_spam,
                            ),
                            Choice(
                                GeneralSettingKeys.ConfirmAction.DISCARD,
                                Res.string.global_settings_confirm_menu_discard,
                            ),
                            Choice(
                                GeneralSettingKeys.ConfirmAction.MARK_ALL_READ,
                                Res.string.global_settings_confirm_menu_mark_all_read,
                            ),
                        ),
                    ),
                ),
            ),
            Section(
                id = "swipe_actions",
                title = Res.string.general_settings_swipe_actions_title,
                rows = listOf(
                    SelectRow(
                        GeneralSettingKeys.SWIPE_ACTION_RIGHT,
                        Res.string.general_settings_right_swipe_title,
                        SWIPE_CHOICES,
                    ),
                    SelectRow(
                        GeneralSettingKeys.SWIPE_ACTION_LEFT,
                        Res.string.general_settings_left_swipe_title,
                        SWIPE_CHOICES,
                    ),
                ),
            ),
            Section(
                id = "interaction",
                title = Res.string.interaction_preferences,
                rows = listOf(
                    SelectRow(
                        GeneralSettingKeys.POST_REMOVE_NAVIGATION,
                        Res.string.general_settings_post_remove_action_title,
                        listOf(
                            Choice(
                                PostRemoveNavigation.ReturnToMessageList.name,
                                Res.string.general_settings_post_remove_action_return_to_list,
                            ),
                            Choice(
                                PostRemoveNavigation.ShowPreviousMessage.name,
                                Res.string.general_settings_post_remove_action_show_previous_message,
                            ),
                            Choice(
                                PostRemoveNavigation.ShowNextMessage.name,
                                Res.string.general_settings_post_remove_action_show_next_message,
                            ),
                        ),
                    ),
                ),
            ),
            Section(
                id = "message_actions",
                title = Res.string.global_settings_messageview_visible_refile_actions_title,
                rows = listOf(
                    SetRow(
                        GeneralSettingKeys.MESSAGE_VIEW_VISIBLE_REFILE_ACTIONS,
                        REFILE_ACTION_ID_PREFIX,
                        listOf(
                            Choice(GeneralSettingKeys.RefileAction.DELETE, Res.string.delete_action),
                            Choice(GeneralSettingKeys.RefileAction.ARCHIVE, Res.string.archive_action),
                            Choice(GeneralSettingKeys.RefileAction.MOVE, Res.string.move_action),
                            Choice(GeneralSettingKeys.RefileAction.COPY, Res.string.copy_action),
                            Choice(GeneralSettingKeys.RefileAction.SPAM, Res.string.spam_action),
                        ),
                    ),
                ),
            ),
            Section(
                id = "privacy",
                title = Res.string.privacy_preferences,
                rows = listOf(
                    SwitchRow(
                        GeneralSettingKeys.PRIVACY_HIDE_USER_AGENT,
                        Res.string.global_settings_privacy_hide_useragent,
                    ),
                    SwitchRow(
                        GeneralSettingKeys.PRIVACY_HIDE_TIME_ZONE,
                        Res.string.global_settings_privacy_hide_timezone,
                    ),
                ),
            ),
            Section(
                id = "notifications",
                title = Res.string.notifications_title,
                rows = listOf(
                    SwitchRow(GeneralSettingKeys.QUIET_TIME_ENABLED, Res.string.quiet_time),
                    SwitchRow(
                        GeneralSettingKeys.DISABLE_NOTIFICATIONS_DURING_QUIET_TIME,
                        Res.string.quiet_time_notification,
                    ),
                    TimeRow(GeneralSettingKeys.QUIET_TIME_STARTS, Res.string.quiet_time_starts),
                    TimeRow(GeneralSettingKeys.QUIET_TIME_ENDS, Res.string.quiet_time_ends),
                    SelectRow(
                        GeneralSettingKeys.LOCK_SCREEN_NOTIFICATION_VISIBILITY,
                        Res.string.global_settings_lock_screen_notification_visibility_title,
                        listOf(
                            Choice(
                                "NOTHING",
                                Res.string.global_settings_lock_screen_notification_visibility_nothing,
                            ),
                            Choice(
                                "APP_NAME",
                                Res.string.global_settings_lock_screen_notification_visibility_app_name,
                            ),
                            Choice(
                                "MESSAGE_COUNT",
                                Res.string.global_settings_lock_screen_notification_visibility_message_count,
                            ),
                            Choice(
                                "SENDERS",
                                Res.string.global_settings_lock_screen_notification_visibility_senders,
                            ),
                            Choice(
                                "EVERYTHING",
                                Res.string.global_settings_lock_screen_notification_visibility_everything,
                            ),
                        ),
                    ),
                ),
            ),
        )
    }
}
