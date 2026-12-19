package net.thunderbird.app.ubuntutouch.settings

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import net.thunderbird.core.preference.display.inboxSettings.DisplayInboxSettings
import net.thunderbird.core.preference.display.inboxSettings.DisplayInboxSettingsPreferenceManager
import net.thunderbird.core.preference.display.visualSettings.message.list.DisplayMessageListSettings
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListPreferencesManager
import net.thunderbird.core.preference.interaction.InteractionSettings
import net.thunderbird.core.preference.interaction.InteractionSettingsPreferenceManager
import net.thunderbird.core.preference.interaction.PostRemoveNavigation
import net.thunderbird.core.preference.notification.NotificationPreference
import net.thunderbird.core.preference.notification.NotificationPreferenceManager

/**
 * Thunderbird's message list preference manager over the Ubuntu Touch `general-settings` file.
 *
 * Density, date format, preview lines, correspondent names, contact names and pictures and the unread background are
 * stored; the other
 * [DisplayMessageListSettings] fields read as Thunderbird's defaults and are not stored, because the UT list has no
 * contact name colouring. The UT only options (sender above subject, stars) are left as they are on save.
 */
internal class UtMessageListPreferencesManager(
    private val preferences: UtGeneralPreferences,
) : MessageListPreferencesManager {
    override fun save(config: DisplayMessageListSettings) {
        preferences.setMessageList(
            preferences.messageList.value.copy(
                density = config.uiDensity,
                dateTimeFormat = config.dateTimeFormat,
                previewLines = config.previewLines,
                showCorrespondentNames = config.isShowCorrespondentNames,
                showContactNames = config.isShowContactName,
                showContactPictures = config.isShowContactPicture,
                backgroundAsUnreadIndicator = config.isUseBackgroundAsUnreadIndicator,
            ),
        )
    }

    override fun getConfig(): DisplayMessageListSettings = preferences.messageList.value.toCore()

    override fun getConfigFlow(): Flow<DisplayMessageListSettings> = preferences.messageList.map { it.toCore() }

    private fun UtMessageListSettings.toCore() = DisplayMessageListSettings(
        uiDensity = density,
        dateTimeFormat = dateTimeFormat,
        previewLines = previewLines,
        isShowCorrespondentNames = showCorrespondentNames,
        isShowContactName = showContactNames,
        isShowContactPicture = showContactPictures,
        isUseBackgroundAsUnreadIndicator = backgroundAsUnreadIndicator,
    )
}

/**
 * Thunderbird's notification preference manager over the same file. Only the lock screen visibility is stored (under
 * its original key); everything else reads as Thunderbird's default.
 */
internal class UtNotificationPreferenceManager(
    private val preferences: UtGeneralPreferences,
) : NotificationPreferenceManager {
    override fun save(config: NotificationPreference) {
        if (config.lockScreenNotificationVisibility != preferences.lockScreenNotificationVisibility.value) {
            preferences.setLockScreenNotificationVisibility(config.lockScreenNotificationVisibility)
        }
        val quietTime = config.toQuietTime()
        if (quietTime != preferences.quietTime.value) preferences.setQuietTime(quietTime)
    }

    override fun getConfig(): NotificationPreference =
        notificationPreference(preferences.lockScreenNotificationVisibility.value, preferences.quietTime.value)

    override fun getConfigFlow(): Flow<NotificationPreference> =
        combine(preferences.lockScreenNotificationVisibility, preferences.quietTime, ::notificationPreference)
}

/**
 * Thunderbird's inbox display manager over the same file: conversation grouping, stars, sender-above-subject and the
 * drawer's unified inbox and starred count are stored (conversation grouping under Thunderbird's
 * `isThreadedViewEnabled` key); the rest read as defaults.
 */
internal class UtDisplayInboxSettingsPreferenceManager(
    private val preferences: UtGeneralPreferences,
) : DisplayInboxSettingsPreferenceManager {
    override fun save(config: DisplayInboxSettings) {
        preferences.setMessageList(
            preferences.messageList.value.copy(
                groupConversations = config.isThreadedViewEnabled,
                showStars = config.isShowMessageListStars,
                senderAboveSubject = config.isMessageListSenderAboveSubject,
            ),
        )
        preferences.setDrawer(
            preferences.drawer.value.copy(
                showUnifiedInbox = config.isShowUnifiedInbox,
                showStarredCount = config.isShowStarredCount,
            ),
        )
    }

    override fun getConfig(): DisplayInboxSettings = toInbox(preferences.messageList.value, preferences.drawer.value)

    override fun getConfigFlow(): Flow<DisplayInboxSettings> =
        combine(preferences.messageList, preferences.drawer, ::toInbox)

    private fun toInbox(messageList: UtMessageListSettings, drawer: UtDrawerSettings) = DisplayInboxSettings(
        isShowUnifiedInbox = drawer.showUnifiedInbox,
        isShowStarredCount = drawer.showStarredCount,
        isShowMessageListStars = messageList.showStars,
        isMessageListSenderAboveSubject = messageList.senderAboveSubject,
        isThreadedViewEnabled = messageList.groupConversations,
    )
}

/**
 * Thunderbird's interaction settings manager over the same file. The delete, spam and mark all read confirmations are
 * stored under their original keys, with the swipe actions and the post-remove navigation; everything else reads as
 * Thunderbird's default and is not stored.
 */
internal class UtInteractionSettingsPreferenceManager(
    private val preferences: UtGeneralPreferences,
) : InteractionSettingsPreferenceManager {
    override fun save(config: InteractionSettings) {
        preferences.setMessageList(
            preferences.messageList.value.copy(
                confirmDelete = config.isConfirmDelete,
                confirmDeleteStarred = config.isConfirmDeleteStarred,
                confirmSpam = config.isConfirmSpam,
                confirmMarkAllRead = config.isConfirmMarkAllRead,
                swipeActions = config.swipeActions,
                postRemoveNavigation = PostRemoveNavigation.entries
                    .firstOrNull { it.name == config.messageViewPostRemoveNavigation }
                    ?: preferences.messageList.value.postRemoveNavigation,
            ),
        )
    }

    override fun getConfig(): InteractionSettings = preferences.messageList.value.toInteractionSettings()

    override fun getConfigFlow(): Flow<InteractionSettings> =
        preferences.messageList.map { it.toInteractionSettings() }
}
