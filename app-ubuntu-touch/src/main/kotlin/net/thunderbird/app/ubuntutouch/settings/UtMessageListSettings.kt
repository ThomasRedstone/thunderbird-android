package net.thunderbird.app.ubuntutouch.settings

import net.thunderbird.core.preference.display.inboxSettings.DISPLAY_SETTINGS_DEFAULT_IS_THREAD_VIEW_ENABLED
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListDateTimeFormat
import net.thunderbird.core.preference.display.visualSettings.message.list.UiDensity
import net.thunderbird.core.preference.interaction.INTERACTION_SETTINGS_DEFAULT_CONFIRM_DELETE
import net.thunderbird.core.preference.interaction.INTERACTION_SETTINGS_DEFAULT_CONFIRM_DELETE_STARRED
import net.thunderbird.core.preference.interaction.INTERACTION_SETTINGS_DEFAULT_CONFIRM_MARK_ALL_READ
import net.thunderbird.core.preference.interaction.INTERACTION_SETTINGS_DEFAULT_CONFIRM_SPAM
import net.thunderbird.core.preference.interaction.InteractionSettings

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
    val confirmSpam: Boolean = INTERACTION_SETTINGS_DEFAULT_CONFIRM_SPAM,
    val confirmMarkAllRead: Boolean = INTERACTION_SETTINGS_DEFAULT_CONFIRM_MARK_ALL_READ,
)

/** Thunderbird's interaction settings with the delete confirmations this client stores; the rest are defaults. */
internal fun UtMessageListSettings.toInteractionSettings() = InteractionSettings(
    isConfirmDelete = confirmDelete,
    isConfirmDeleteStarred = confirmDeleteStarred,
    isConfirmSpam = confirmSpam,
    isConfirmMarkAllRead = confirmMarkAllRead,
)
