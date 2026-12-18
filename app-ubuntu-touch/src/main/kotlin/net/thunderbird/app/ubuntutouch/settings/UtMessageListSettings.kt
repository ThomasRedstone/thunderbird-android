package net.thunderbird.app.ubuntutouch.settings

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import net.thunderbird.core.preference.display.inboxSettings.DISPLAY_SETTINGS_DEFAULT_IS_THREAD_VIEW_ENABLED
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListDateTimeFormat
import net.thunderbird.core.preference.display.visualSettings.message.list.UiDensity
import net.thunderbird.core.preference.interaction.INTERACTION_SETTINGS_DEFAULT_CONFIRM_DELETE
import net.thunderbird.core.preference.interaction.INTERACTION_SETTINGS_DEFAULT_CONFIRM_DELETE_STARRED
import net.thunderbird.core.preference.interaction.InteractionSettings
import net.thunderbird.core.ui.setting.Setting
import net.thunderbird.core.ui.setting.SettingDecoration
import net.thunderbird.core.ui.setting.SettingValue
import net.thunderbird.core.ui.setting.SettingValue.Select.SelectOption

/**
 * The message list options of Thunderbird's display settings that the Ubuntu Touch list renders.
 *
 * The types are Thunderbird's own ([UiDensity], [MessageListDateTimeFormat]). Only options the shared list actually
 * reads here are kept: contact pictures, correspondent names and preview lines are not, because the list adapter
 * has no avatar source or message preview to feed them. Conversation grouping and the delete confirmations are
 * Thunderbird's own settings ([groupConversations] is its `isThreadedViewEnabled`, [confirmDelete] and
 * [confirmDeleteStarred] its interaction settings) and default as Thunderbird does.
 */
internal data class UtMessageListSettings(
    val density: UiDensity = UiDensity.Default,
    val dateTimeFormat: MessageListDateTimeFormat = MessageListDateTimeFormat.Contextual,
    val senderAboveSubject: Boolean = true,
    val showStars: Boolean = true,
    val groupConversations: Boolean = DISPLAY_SETTINGS_DEFAULT_IS_THREAD_VIEW_ENABLED,
    val confirmDelete: Boolean = INTERACTION_SETTINGS_DEFAULT_CONFIRM_DELETE,
    val confirmDeleteStarred: Boolean = INTERACTION_SETTINGS_DEFAULT_CONFIRM_DELETE_STARRED,
)

/** Thunderbird's interaction settings with the delete confirmations this client stores; the rest are defaults. */
internal fun UtMessageListSettings.toInteractionSettings() = InteractionSettings(
    isConfirmDelete = confirmDelete,
    isConfirmDeleteStarred = confirmDeleteStarred,
)

internal const val DENSITY_ID = "message_list_density"
internal const val DATE_FORMAT_ID = "message_list_date_format"
internal const val SENDER_ABOVE_SUBJECT_ID = "message_list_sender_above_subject"
internal const val SHOW_STARS_ID = "message_list_show_stars"
internal const val GROUP_CONVERSATIONS_ID = "message_list_group_conversations"
internal const val CONFIRM_DELETE_ID = "message_list_confirm_delete"
internal const val CONFIRM_DELETE_STARRED_ID = "message_list_confirm_delete_starred"

private fun densityOption(value: UiDensity) = SelectOption(value.name) {
    when (value) {
        UiDensity.Compact -> "Compact"
        UiDensity.Default -> "Default"
        UiDensity.Relaxed -> "Relaxed"
    }
}

private fun dateFormatOption(value: MessageListDateTimeFormat) = SelectOption(value.name) {
    when (value) {
        MessageListDateTimeFormat.Contextual -> "Contextual"
        MessageListDateTimeFormat.Full -> "Full date and time"
        MessageListDateTimeFormat.ISO -> "ISO 8601"
    }
}

/** The settings rows for the message list section. */
internal fun messageListSettingRows(settings: UtMessageListSettings): ImmutableList<Setting> = persistentListOf(
    SettingDecoration.SectionHeader("message_list_header", { "Message list" }),
    SettingValue.Select(
        id = DENSITY_ID,
        title = { "Density" },
        displayValueAsSecondaryText = true,
        value = densityOption(settings.density),
        options = UiDensity.entries.map(::densityOption).toImmutableList(),
    ),
    SettingValue.Select(
        id = DATE_FORMAT_ID,
        title = { "Date format" },
        displayValueAsSecondaryText = true,
        value = dateFormatOption(settings.dateTimeFormat),
        options = MessageListDateTimeFormat.entries.map(::dateFormatOption).toImmutableList(),
    ),
    SettingValue.Switch(
        id = SENDER_ABOVE_SUBJECT_ID,
        title = { "Show sender above subject" },
        value = settings.senderAboveSubject,
    ),
    SettingValue.Switch(
        id = SHOW_STARS_ID,
        title = { "Show star button" },
        value = settings.showStars,
    ),
    SettingValue.Switch(
        id = GROUP_CONVERSATIONS_ID,
        title = { "Group messages by conversation" },
        value = settings.groupConversations,
    ),
    SettingValue.Switch(
        id = CONFIRM_DELETE_ID,
        title = { "Confirm before deleting" },
        value = settings.confirmDelete,
    ),
    SettingValue.Switch(
        id = CONFIRM_DELETE_STARRED_ID,
        title = { "Confirm before deleting starred messages" },
        value = settings.confirmDeleteStarred,
    ),
)

/** Applies a changed row to [this], or returns [this] when [setting] is not a message list setting. */
internal fun UtMessageListSettings.with(setting: SettingValue<*>): UtMessageListSettings = when (setting.id) {
    DENSITY_ID -> UiDensity.entries.firstOrNull { it.name == (setting.value as? SelectOption)?.id }
        ?.let { copy(density = it) } ?: this

    DATE_FORMAT_ID -> MessageListDateTimeFormat.entries.firstOrNull { it.name == (setting.value as? SelectOption)?.id }
        ?.let { copy(dateTimeFormat = it) } ?: this

    else -> (setting.value as? Boolean)?.let { withSwitch(setting.id, it) } ?: this
}

private fun UtMessageListSettings.withSwitch(id: String, value: Boolean): UtMessageListSettings = when (id) {
    SENDER_ABOVE_SUBJECT_ID -> copy(senderAboveSubject = value)
    SHOW_STARS_ID -> copy(showStars = value)
    GROUP_CONVERSATIONS_ID -> copy(groupConversations = value)
    CONFIRM_DELETE_ID -> copy(confirmDelete = value)
    CONFIRM_DELETE_STARRED_ID -> copy(confirmDeleteStarred = value)
    else -> this
}
