package net.thunderbird.app.ubuntutouch.settings

import net.thunderbird.core.common.action.SwipeActions
import net.thunderbird.core.common.contact.ContactLookup
import net.thunderbird.core.preference.display.inboxSettings.DISPLAY_SETTINGS_DEFAULT_IS_MESSAGE_LIST_SENDER_ABOVE_SUBJECT
import net.thunderbird.core.preference.display.inboxSettings.DISPLAY_SETTINGS_DEFAULT_IS_SHOW_STAR_COUNT
import net.thunderbird.core.preference.display.inboxSettings.DISPLAY_SETTINGS_DEFAULT_IS_THREAD_VIEW_ENABLED
import net.thunderbird.core.preference.display.visualSettings.DISPLAY_SETTINGS_DEFAULT_DRAWER_EXPAND_ALL_FOLDER
import net.thunderbird.core.preference.display.visualSettings.DISPLAY_SETTINGS_DEFAULT_IS_USE_MESSAGE_VIEW_FIXED_WIDTH_FONT
import net.thunderbird.core.preference.display.visualSettings.message.list.MESSAGE_LIST_SETTINGS_DEFAULT_IS_SHOW_CONTACT_NAME
import net.thunderbird.core.preference.display.visualSettings.message.list.MESSAGE_LIST_SETTINGS_DEFAULT_IS_SHOW_CONTACT_PICTURE
import net.thunderbird.core.preference.display.visualSettings.message.list.MESSAGE_LIST_SETTINGS_DEFAULT_IS_SHOW_CORRESPONDENT_NAMES
import net.thunderbird.core.preference.display.visualSettings.message.list.MESSAGE_LIST_SETTINGS_DEFAULT_IS_USE_BACKGROUND_AS_INDICATOR
import net.thunderbird.core.preference.display.visualSettings.message.list.MESSAGE_LIST_SETTINGS_DEFAULT_PREVIEW_LINES
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListDateTimeFormat
import net.thunderbird.core.preference.display.visualSettings.message.list.UiDensity
import net.thunderbird.core.preference.interaction.INTERACTION_SETTINGS_DEFAULT_CONFIRM_DELETE
import net.thunderbird.core.preference.interaction.INTERACTION_SETTINGS_DEFAULT_CONFIRM_DELETE_STARRED
import net.thunderbird.core.preference.interaction.INTERACTION_SETTINGS_DEFAULT_CONFIRM_MARK_ALL_READ
import net.thunderbird.core.preference.interaction.INTERACTION_SETTINGS_DEFAULT_CONFIRM_SPAM
import net.thunderbird.core.preference.interaction.INTERACTION_SETTINGS_DEFAULT_SWIPE_ACTION
import net.thunderbird.core.preference.interaction.InteractionSettings
import net.thunderbird.core.preference.interaction.PostRemoveNavigation
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderRefileVisibility

/**
 * The message list options of Thunderbird's display settings that the Ubuntu Touch list renders.
 *
 * The types are Thunderbird's own ([UiDensity], [MessageListDateTimeFormat]). Only options the shared list actually
 * reads here are kept: preview lines, correspondent names, contact names and pictures and the unread background are;
 * contact colours are not. Conversation grouping and the delete confirmations are
 * Thunderbird's own settings ([groupConversations] is its `isThreadedViewEnabled`, [confirmDelete] and
 * [confirmDeleteStarred] its interaction settings) and default as Thunderbird does.
 */
internal data class UtMessageListSettings(
    val density: UiDensity = UiDensity.Default,
    val dateTimeFormat: MessageListDateTimeFormat = MessageListDateTimeFormat.Contextual,
    val senderAboveSubject: Boolean = DISPLAY_SETTINGS_DEFAULT_IS_MESSAGE_LIST_SENDER_ABOVE_SUBJECT,
    val showStars: Boolean = true,
    val groupConversations: Boolean = DISPLAY_SETTINGS_DEFAULT_IS_THREAD_VIEW_ENABLED,
    val confirmDelete: Boolean = INTERACTION_SETTINGS_DEFAULT_CONFIRM_DELETE,
    val confirmDeleteStarred: Boolean = INTERACTION_SETTINGS_DEFAULT_CONFIRM_DELETE_STARRED,
    val previewLines: Int = MESSAGE_LIST_SETTINGS_DEFAULT_PREVIEW_LINES,
    val showCorrespondentNames: Boolean = MESSAGE_LIST_SETTINGS_DEFAULT_IS_SHOW_CORRESPONDENT_NAMES,
    /** Thunderbird's `isShowContactName`: a sender found in the address book is listed under its contact name. */
    val showContactNames: Boolean = MESSAGE_LIST_SETTINGS_DEFAULT_IS_SHOW_CONTACT_NAME,
    /** Thunderbird's `isShowContactPicture`: the list and reader draw the sender's contact picture or initial. */
    val showContactPictures: Boolean = MESSAGE_LIST_SETTINGS_DEFAULT_IS_SHOW_CONTACT_PICTURE,
    /**
     * The phone address book, attached by [UtGeneralPreferences]; not a stored setting. Null where there is none, in
     * which case the two contact options have nothing to show.
     */
    val contacts: ContactLookup? = null,
    val backgroundAsUnreadIndicator: Boolean = MESSAGE_LIST_SETTINGS_DEFAULT_IS_USE_BACKGROUND_AS_INDICATOR,
    /** Thunderbird's `isUseMessageViewFixedWidthFont`: the reader draws message bodies in a monospace font. */
    val fixedWidthFont: Boolean = DISPLAY_SETTINGS_DEFAULT_IS_USE_MESSAGE_VIEW_FIXED_WIDTH_FONT,
    val confirmSpam: Boolean = INTERACTION_SETTINGS_DEFAULT_CONFIRM_SPAM,
    val confirmMarkAllRead: Boolean = INTERACTION_SETTINGS_DEFAULT_CONFIRM_MARK_ALL_READ,
    /** Thunderbird's swipe actions (`INTERACTION_SETTINGS_DEFAULT_SWIPE_ACTION` by default). */
    val swipeActions: SwipeActions = INTERACTION_SETTINGS_DEFAULT_SWIPE_ACTION,
    /** Where the reader goes once the open message is deleted, archived or moved. */
    val postRemoveNavigation: PostRemoveNavigation = PostRemoveNavigation.ReturnToMessageList,
    /** Which refile actions the reader shows in its bar (Thunderbird's `isMessageView*ActionVisible`). */
    val refileVisibility: ReaderRefileVisibility = ReaderRefileVisibility(),
)

/** Thunderbird's interaction settings with the delete confirmations this client stores; the rest are defaults. */
internal fun UtMessageListSettings.toInteractionSettings() = InteractionSettings(
    isConfirmDelete = confirmDelete,
    isConfirmDeleteStarred = confirmDeleteStarred,
    isConfirmSpam = confirmSpam,
    isConfirmMarkAllRead = confirmMarkAllRead,
    swipeActions = swipeActions,
    messageViewPostRemoveNavigation = postRemoveNavigation.name,
)

/**
 * The navigation drawer options of Thunderbird's display settings, stored under its own keys (`showUnifiedInbox`,
 * `showStarredCount`, `drawerExpandAllFolder`). Starred counts and expanded folders default as Thunderbird does. The
 * unified inbox defaults to on: Thunderbird's `UnifiedInboxConfigurator` turns it on once there are two accounts, and
 * this client has no configurator, so the drawer offers it from two accounts unless the user switches it off.
 */
internal data class UtDrawerSettings(
    val showUnifiedInbox: Boolean = true,
    val showStarredCount: Boolean = DISPLAY_SETTINGS_DEFAULT_IS_SHOW_STAR_COUNT,
    val expandAllFolders: Boolean = DISPLAY_SETTINGS_DEFAULT_DRAWER_EXPAND_ALL_FOLDER,
)

/**
 * Thunderbird's privacy settings (`isHideUserAgent`, `isHideTimeZone`), read when a message is built: the sent date is
 * written in UTC and no User-Agent header is added.
 */
internal data class UtPrivacySettings(
    val hideUserAgent: Boolean = false,
    val hideTimeZone: Boolean = false,
)
