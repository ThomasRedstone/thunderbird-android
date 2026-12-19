package net.thunderbird.app.ubuntutouch.settings

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import net.thunderbird.core.common.appConfig.PlatformConfigProvider
import net.thunderbird.core.preference.AppTheme
import net.thunderbird.core.preference.GeneralSettings
import net.thunderbird.core.preference.GeneralSettingsManager
import net.thunderbird.core.preference.LockScreenNotificationVisibility
import net.thunderbird.core.preference.display.DisplaySettings
import net.thunderbird.core.preference.display.coreSettings.DisplayCoreSettings
import net.thunderbird.core.preference.display.inboxSettings.DisplayInboxSettings
import net.thunderbird.core.preference.display.visualSettings.DisplayVisualSettings
import net.thunderbird.core.preference.display.visualSettings.message.list.DisplayMessageListSettings
import net.thunderbird.core.preference.interaction.PostRemoveNavigation
import net.thunderbird.core.preference.privacy.PrivacySettings
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderRefileVisibility
import net.thunderbird.feature.settings.general.GeneralSettingKeys
import net.thunderbird.feature.settings.general.confirmActionKey
import net.thunderbird.feature.settings.general.refileActionKey

/**
 * Thunderbird's [GeneralSettings] aggregate over the Ubuntu Touch `general-settings` file, so the shared general
 * settings screen can read and write it through the same mapping Android uses.
 *
 * Only what the file stores is read and written: the theme, the message list options, the delete, spam and
 * mark all read confirmations, Quiet Time and the lock screen visibility. Every other field reads as
 * Thunderbird's default and is dropped on [save], which is why the shared screen is only given the rows for the
 * stored ones (see [UT_GENERAL_SETTING_KEYS]).
 *
 * This is not the fixed-default `UtGeneralSettingsManager` that the message store and quoting read.
 */
internal class UtPreferencesGeneralSettingsManager(
    private val preferences: UtGeneralPreferences,
) : GeneralSettingsManager {
    @Deprecated("Use getConfig()", ReplaceWith("getConfig()"))
    override fun getSettings(): GeneralSettings = getConfig()

    @Deprecated("Use getConfigFlow()", ReplaceWith("getConfigFlow()"))
    override fun getSettingsFlow(): Flow<GeneralSettings> = getConfigFlow()

    override fun getConfig(): GeneralSettings = build(
        preferences.theme.value,
        preferences.messageList.value,
        preferences.lockScreenNotificationVisibility.value,
        preferences.drawer.value,
        preferences.quietTime.value,
        preferences.privacy.value,
    )

    override fun getConfigFlow(): Flow<GeneralSettings> = combine(
        combine(preferences.theme, preferences.messageList, preferences.lockScreenNotificationVisibility, ::Triple),
        combine(preferences.drawer, preferences.quietTime, preferences.privacy, ::Triple),
    ) { (theme, messageList, lockScreen), (drawer, quietTime, privacy) ->
        build(theme, messageList, lockScreen, drawer, quietTime, privacy)
    }

    override fun save(config: GeneralSettings) {
        val list = config.display.visualSettings.messageListSettings
        val inbox = config.display.inboxSettings
        val interaction = config.interaction
        if (config.display.coreSettings.appTheme != preferences.theme.value) {
            preferences.setTheme(config.display.coreSettings.appTheme)
        }
        val messageList = preferences.messageList.value.copy(
            density = list.uiDensity,
            dateTimeFormat = list.dateTimeFormat,
            previewLines = list.previewLines,
            showCorrespondentNames = list.isShowCorrespondentNames,
            showContactNames = list.isShowContactName,
            showContactPictures = list.isShowContactPicture,
            backgroundAsUnreadIndicator = list.isUseBackgroundAsUnreadIndicator,
            senderAboveSubject = inbox.isMessageListSenderAboveSubject,
            showStars = inbox.isShowMessageListStars,
            groupConversations = inbox.isThreadedViewEnabled,
            confirmDelete = interaction.isConfirmDelete,
            confirmDeleteStarred = interaction.isConfirmDeleteStarred,
            fixedWidthFont = config.display.visualSettings.isUseMessageViewFixedWidthFont,
            confirmSpam = interaction.isConfirmSpam,
            confirmMarkAllRead = interaction.isConfirmMarkAllRead,
            swipeActions = interaction.swipeActions,
            postRemoveNavigation = PostRemoveNavigation.entries
                .firstOrNull { it.name == interaction.messageViewPostRemoveNavigation }
                ?: preferences.messageList.value.postRemoveNavigation,
            refileVisibility = ReaderRefileVisibility(
                delete = config.display.visualSettings.isMessageViewDeleteActionVisible,
                archive = config.display.visualSettings.isMessageViewArchiveActionVisible,
                move = config.display.visualSettings.isMessageViewMoveActionVisible,
            ),
        )
        if (messageList != preferences.messageList.value) preferences.setMessageList(messageList)
        val drawer = UtDrawerSettings(
            showUnifiedInbox = inbox.isShowUnifiedInbox,
            showStarredCount = inbox.isShowStarredCount,
            expandAllFolders = config.display.visualSettings.drawerExpandAllFolder,
        )
        if (drawer != preferences.drawer.value) preferences.setDrawer(drawer)
        val lockScreen = config.notification.lockScreenNotificationVisibility
        if (lockScreen != preferences.lockScreenNotificationVisibility.value) {
            preferences.setLockScreenNotificationVisibility(lockScreen)
        }
        val quietTime = config.notification.toQuietTime()
        if (quietTime != preferences.quietTime.value) preferences.setQuietTime(quietTime)
        val privacy = UtPrivacySettings(config.privacy.isHideUserAgent, config.privacy.isHideTimeZone)
        if (privacy != preferences.privacy.value) preferences.setPrivacy(privacy)
    }

    private fun build(
        theme: AppTheme,
        messageList: UtMessageListSettings,
        lockScreen: LockScreenNotificationVisibility,
        drawer: UtDrawerSettings,
        quietTime: UtQuietTime,
        privacy: UtPrivacySettings,
    ) = GeneralSettings(
        platformConfigProvider = UtPlatformConfigProvider,
        notification = notificationPreference(lockScreen, quietTime),
        display = DisplaySettings(
            coreSettings = DisplayCoreSettings(appTheme = theme),
            inboxSettings = DisplayInboxSettings(
                isShowUnifiedInbox = drawer.showUnifiedInbox,
                isShowStarredCount = drawer.showStarredCount,
                isShowMessageListStars = messageList.showStars,
                isMessageListSenderAboveSubject = messageList.senderAboveSubject,
                isThreadedViewEnabled = messageList.groupConversations,
            ),
            visualSettings = DisplayVisualSettings(
                drawerExpandAllFolder = drawer.expandAllFolders,
                isMessageViewDeleteActionVisible = messageList.refileVisibility.delete,
                isMessageViewArchiveActionVisible = messageList.refileVisibility.archive,
                isMessageViewMoveActionVisible = messageList.refileVisibility.move,
                isUseMessageViewFixedWidthFont = messageList.fixedWidthFont,
                messageListSettings = DisplayMessageListSettings(
                    uiDensity = messageList.density,
                    dateTimeFormat = messageList.dateTimeFormat,
                    previewLines = messageList.previewLines,
                    isShowCorrespondentNames = messageList.showCorrespondentNames,
                    isShowContactName = messageList.showContactNames,
                    isShowContactPicture = messageList.showContactPictures,
                    isUseBackgroundAsUnreadIndicator = messageList.backgroundAsUnreadIndicator,
                ),
            ),
        ),
        interaction = messageList.toInteractionSettings(),
        privacy = PrivacySettings(isHideTimeZone = privacy.hideTimeZone, isHideUserAgent = privacy.hideUserAgent),
    )

    private object UtPlatformConfigProvider : PlatformConfigProvider {
        override val isDebug: Boolean = false
    }
}

/**
 * The general settings the Ubuntu Touch file stores, so the ones [UtPreferencesGeneralSettingsManager] can honour:
 * theme, message list density, date format, preview lines, stars, correspondent names, contact names and pictures,
 * sender above subject, the unread background, conversation grouping, the drawer options (unified inbox, starred
 * counts, expanded folders),
 * the delete, spam and mark all read confirmations, the fixed-width message font, and Quiet Time (on, disable
 * notifications, start and end). Auto-fit width stays out: the Qt web viewer has no overview mode. The lock screen row
 * is a Thunderbird setting too, but it keeps its own Ubuntu Touch wording and sits in the Ubuntu Touch section.
 * Everything else in Thunderbird's general settings is left out; the list is in
 * docs/engineering/ubuntu-touch-settings-port-plan.md.
 */
internal val UT_GENERAL_SETTING_KEYS: Set<String> = setOf(
    GeneralSettingKeys.THEME,
    GeneralSettingKeys.MESSAGE_LIST_DENSITY,
    GeneralSettingKeys.MESSAGE_LIST_DATE_TIME_FORMAT,
    GeneralSettingKeys.MESSAGE_LIST_PREVIEW_LINES,
    GeneralSettingKeys.MESSAGE_LIST_STARS,
    GeneralSettingKeys.MESSAGE_LIST_SHOW_CORRESPONDENT_NAMES,
    GeneralSettingKeys.MESSAGE_LIST_SHOW_CONTACT_NAME,
    GeneralSettingKeys.MESSAGE_LIST_SHOW_CONTACT_PICTURE,
    GeneralSettingKeys.MESSAGE_LIST_BACKGROUND_AS_UNREAD_INDICATOR,
    GeneralSettingKeys.MESSAGE_LIST_SENDER_ABOVE_SUBJECT,
    GeneralSettingKeys.THREADED_VIEW,
    GeneralSettingKeys.DRAWER_EXPAND_ALL_FOLDER,
    GeneralSettingKeys.SHOW_UNIFIED_INBOX,
    GeneralSettingKeys.SHOW_STARRED_COUNT,
    GeneralSettingKeys.MESSAGE_VIEW_FIXED_WIDTH_FONT,
    confirmActionKey(GeneralSettingKeys.ConfirmAction.DELETE),
    confirmActionKey(GeneralSettingKeys.ConfirmAction.DELETE_STARRED),
    confirmActionKey(GeneralSettingKeys.ConfirmAction.SPAM),
    confirmActionKey(GeneralSettingKeys.ConfirmAction.MARK_ALL_READ),
    GeneralSettingKeys.QUIET_TIME_ENABLED,
    GeneralSettingKeys.DISABLE_NOTIFICATIONS_DURING_QUIET_TIME,
    GeneralSettingKeys.QUIET_TIME_STARTS,
    GeneralSettingKeys.QUIET_TIME_ENDS,
    GeneralSettingKeys.SWIPE_ACTION_RIGHT,
    GeneralSettingKeys.SWIPE_ACTION_LEFT,
    GeneralSettingKeys.POST_REMOVE_NAVIGATION,
    refileActionKey(GeneralSettingKeys.RefileAction.DELETE),
    refileActionKey(GeneralSettingKeys.RefileAction.ARCHIVE),
    refileActionKey(GeneralSettingKeys.RefileAction.MOVE),
    GeneralSettingKeys.PRIVACY_HIDE_USER_AGENT,
    GeneralSettingKeys.PRIVACY_HIDE_TIME_ZONE,
)
