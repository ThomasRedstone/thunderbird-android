package net.thunderbird.feature.settings.general

import net.thunderbird.core.preference.BodyContentType
import net.thunderbird.core.preference.GeneralSettings
import net.thunderbird.core.preference.GeneralSettingsManager
import net.thunderbird.core.preference.LockScreenNotificationVisibility
import net.thunderbird.core.preference.SplitViewMode
import net.thunderbird.core.preference.display.coreSettings.DisplayCoreSettings
import net.thunderbird.core.preference.display.inboxSettings.DisplayInboxSettings
import net.thunderbird.core.preference.display.visualSettings.DisplayVisualSettings
import net.thunderbird.core.preference.display.visualSettings.message.list.DisplayMessageListSettings
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListDateTimeFormat
import net.thunderbird.core.preference.display.visualSettings.message.list.UiDensity
import net.thunderbird.core.preference.interaction.InteractionSettings
import net.thunderbird.core.preference.interaction.PostMarkAsUnreadNavigation
import net.thunderbird.core.preference.update
import net.thunderbird.feature.settings.general.GeneralSettingKeys.ConfirmAction
import net.thunderbird.feature.settings.general.GeneralSettingKeys.RefileAction

/**
 * Maps the preference keys of Thunderbird's general settings screen onto [GeneralSettings].
 *
 * This is the platform neutral part of Android's `GeneralSettingsDataStore`: the key to value mapping and the string
 * encodings of the enum choices. Keys that reach beyond [GeneralSettings] (language, telemetry, font sizes, the
 * background sync job) are not handled here; the getters return `null` and the setters `false` for them so the
 * caller can handle them.
 */
@Suppress("TooManyFunctions")
class GeneralSettingsPreferenceMapping(private val manager: GeneralSettingsManager) {

    /** Keys [getBoolean] and [putBoolean] handle. */
    val booleanKeys: Set<String> get() = booleans.keys

    /** Keys [getString] and [putString] handle. */
    val stringKeys: Set<String> get() = strings.keys

    fun getBoolean(key: String): Boolean? = booleans[key]?.get(manager.getConfig())

    fun putBoolean(key: String, value: Boolean): Boolean {
        val lens = booleans[key] ?: return false
        manager.update { lens.set(it, value) }
        return true
    }

    fun getInt(key: String): Int? = if (key == GeneralSettingKeys.MESSAGE_LIST_CONTACT_NAME_COLOR) {
        manager.getConfig().display.visualSettings.messageListSettings.contactNameColor
    } else {
        null
    }

    fun putInt(key: String, value: Int): Boolean {
        if (key != GeneralSettingKeys.MESSAGE_LIST_CONTACT_NAME_COLOR) return false
        manager.update { settings -> settings.messageList { copy(contactNameColor = value) } }
        return true
    }

    fun getString(key: String): String? = strings[key]?.get(manager.getConfig())

    /**
     * Stores [value] for [key]. Returns `false` when the key is not handled here.
     *
     * @throws IllegalArgumentException when [value] is not one of the key's choices.
     */
    fun putString(key: String, value: String): Boolean {
        val lens = strings[key] ?: return false
        manager.update { lens.set(it, value) }
        return true
    }

    fun getStringSet(key: String): Set<String>? {
        val settings = manager.getConfig()
        return when (key) {
            GeneralSettingKeys.CONFIRM_ACTIONS -> confirmActions(settings.interaction)
            GeneralSettingKeys.MESSAGE_VIEW_VISIBLE_REFILE_ACTIONS -> refileActions(settings.display.visualSettings)
            else -> null
        }
    }

    private fun confirmActions(interaction: InteractionSettings): Set<String> = buildSet {
        if (interaction.isConfirmDelete) add(ConfirmAction.DELETE)
        if (interaction.isConfirmDeleteStarred) add(ConfirmAction.DELETE_STARRED)
        if (interaction.isConfirmDeleteFromNotification) add(ConfirmAction.DELETE_FROM_NOTIFICATION)
        if (interaction.isConfirmSpam) add(ConfirmAction.SPAM)
        if (interaction.isConfirmDiscardMessage) add(ConfirmAction.DISCARD)
        if (interaction.isConfirmMarkAllRead) add(ConfirmAction.MARK_ALL_READ)
    }

    private fun refileActions(visual: DisplayVisualSettings): Set<String> = buildSet {
        if (visual.isMessageViewDeleteActionVisible) add(RefileAction.DELETE)
        if (visual.isMessageViewArchiveActionVisible) add(RefileAction.ARCHIVE)
        if (visual.isMessageViewMoveActionVisible) add(RefileAction.MOVE)
        if (visual.isMessageViewCopyActionVisible) add(RefileAction.COPY)
        if (visual.isMessageViewSpamActionVisible) add(RefileAction.SPAM)
    }

    fun putStringSet(key: String, values: Set<String>): Boolean {
        when (key) {
            GeneralSettingKeys.CONFIRM_ACTIONS -> manager.update { settings ->
                settings.copy(
                    interaction = settings.interaction.copy(
                        isConfirmDelete = ConfirmAction.DELETE in values,
                        isConfirmDeleteStarred = ConfirmAction.DELETE_STARRED in values,
                        isConfirmDeleteFromNotification = ConfirmAction.DELETE_FROM_NOTIFICATION in values,
                        isConfirmSpam = ConfirmAction.SPAM in values,
                        isConfirmDiscardMessage = ConfirmAction.DISCARD in values,
                        isConfirmMarkAllRead = ConfirmAction.MARK_ALL_READ in values,
                    ),
                )
            }

            GeneralSettingKeys.MESSAGE_VIEW_VISIBLE_REFILE_ACTIONS -> manager.update { settings ->
                settings.visual {
                    copy(
                        isMessageViewArchiveActionVisible = RefileAction.ARCHIVE in values,
                        isMessageViewDeleteActionVisible = RefileAction.DELETE in values,
                        isMessageViewMoveActionVisible = RefileAction.MOVE in values,
                        isMessageViewCopyActionVisible = RefileAction.COPY in values,
                        isMessageViewSpamActionVisible = RefileAction.SPAM in values,
                    )
                }
            }

            else -> return false
        }
        return true
    }

    private class BooleanLens(
        val get: (GeneralSettings) -> Boolean,
        val set: (GeneralSettings, Boolean) -> GeneralSettings,
    )

    private class StringLens(
        val get: (GeneralSettings) -> String,
        val set: (GeneralSettings, String) -> GeneralSettings,
    )

    private val booleans: Map<String, BooleanLens> = mapOf(
        GeneralSettingKeys.FIXED_MESSAGE_VIEW_THEME to BooleanLens(
            { it.display.coreSettings.fixedMessageViewTheme },
            { s, v -> s.core { copy(fixedMessageViewTheme = v) } },
        ),
        GeneralSettingKeys.SHOW_UNIFIED_INBOX to BooleanLens(
            { it.display.inboxSettings.isShowUnifiedInbox },
            { s, v -> s.inbox { copy(isShowUnifiedInbox = v) } },
        ),
        GeneralSettingKeys.SHOW_STARRED_COUNT to BooleanLens(
            { it.display.inboxSettings.isShowStarredCount },
            { s, v -> s.inbox { copy(isShowStarredCount = v) } },
        ),
        GeneralSettingKeys.MESSAGE_LIST_STARS to BooleanLens(
            { it.display.inboxSettings.isShowMessageListStars },
            { s, v -> s.inbox { copy(isShowMessageListStars = v) } },
        ),
        GeneralSettingKeys.MESSAGE_LIST_SENDER_ABOVE_SUBJECT to BooleanLens(
            { it.display.inboxSettings.isMessageListSenderAboveSubject },
            { s, v -> s.inbox { copy(isMessageListSenderAboveSubject = v) } },
        ),
        GeneralSettingKeys.SHOW_COMPOSE_BUTTON to BooleanLens(
            { it.display.inboxSettings.isShowComposeButtonOnMessageList },
            { s, v -> s.inbox { copy(isShowComposeButtonOnMessageList = v) } },
        ),
        GeneralSettingKeys.THREADED_VIEW to BooleanLens(
            { it.display.inboxSettings.isThreadedViewEnabled },
            { s, v -> s.inbox { copy(isThreadedViewEnabled = v) } },
        ),
        GeneralSettingKeys.MESSAGE_LIST_SHOW_CORRESPONDENT_NAMES to BooleanLens(
            { it.display.visualSettings.messageListSettings.isShowCorrespondentNames },
            { s, v -> s.messageList { copy(isShowCorrespondentNames = v) } },
        ),
        GeneralSettingKeys.MESSAGE_LIST_SHOW_CONTACT_NAME to BooleanLens(
            { it.display.visualSettings.messageListSettings.isShowContactName },
            { s, v -> s.messageList { copy(isShowContactName = v) } },
        ),
        GeneralSettingKeys.MESSAGE_LIST_CHANGE_CONTACT_NAME_COLOR to BooleanLens(
            { it.display.visualSettings.messageListSettings.isChangeContactNameColor },
            { s, v -> s.messageList { copy(isChangeContactNameColor = v) } },
        ),
        GeneralSettingKeys.MESSAGE_LIST_SHOW_CONTACT_PICTURE to BooleanLens(
            { it.display.visualSettings.messageListSettings.isShowContactPicture },
            { s, v -> s.messageList { copy(isShowContactPicture = v) } },
        ),
        GeneralSettingKeys.MESSAGE_LIST_COLORIZE_MISSING_CONTACT_PICTURES to BooleanLens(
            { it.display.visualSettings.messageListSettings.isColorizeMissingContactPictures },
            { s, v -> s.messageList { copy(isColorizeMissingContactPictures = v) } },
        ),
        GeneralSettingKeys.MESSAGE_LIST_BACKGROUND_AS_UNREAD_INDICATOR to BooleanLens(
            { it.display.visualSettings.messageListSettings.isUseBackgroundAsUnreadIndicator },
            { s, v -> s.messageList { copy(isUseBackgroundAsUnreadIndicator = v) } },
        ),
        GeneralSettingKeys.MESSAGE_VIEW_FIXED_WIDTH_FONT to BooleanLens(
            { it.display.visualSettings.isUseMessageViewFixedWidthFont },
            { s, v -> s.visual { copy(isUseMessageViewFixedWidthFont = v) } },
        ),
        GeneralSettingKeys.MESSAGE_VIEW_AUTOFIT_WIDTH to BooleanLens(
            { it.display.visualSettings.isAutoFitWidth },
            { s, v -> s.visual { copy(isAutoFitWidth = v) } },
        ),
        GeneralSettingKeys.DRAWER_EXPAND_ALL_FOLDER to BooleanLens(
            { it.display.visualSettings.drawerExpandAllFolder },
            { s, v -> s.visual { copy(drawerExpandAllFolder = v) } },
        ),
        GeneralSettingKeys.QUIET_TIME_ENABLED to BooleanLens(
            { it.notification.isQuietTimeEnabled },
            { s, v -> s.copy(notification = s.notification.copy(isQuietTimeEnabled = v)) },
        ),
        // The preference is phrased the other way round from the stored value.
        GeneralSettingKeys.DISABLE_NOTIFICATIONS_DURING_QUIET_TIME to BooleanLens(
            { !it.notification.isNotificationDuringQuietTimeEnabled },
            { s, v -> s.copy(notification = s.notification.copy(isNotificationDuringQuietTimeEnabled = !v)) },
        ),
        GeneralSettingKeys.NOTIFICATION_SUMMARY_DELETE to BooleanLens(
            { it.notification.isSummaryDeleteActionEnabled },
            { s, v -> s.copy(notification = s.notification.copy(isSummaryDeleteActionEnabled = v)) },
        ),
        GeneralSettingKeys.NOTIFICATION_SHOW_CONTACT_PICTURE to BooleanLens(
            { it.notification.isShowContactPictureInNotification },
            { s, v -> s.copy(notification = s.notification.copy(isShowContactPictureInNotification = v)) },
        ),
        GeneralSettingKeys.PRIVACY_HIDE_USER_AGENT to BooleanLens(
            { it.privacy.isHideUserAgent },
            { s, v -> s.copy(privacy = s.privacy.copy(isHideUserAgent = v)) },
        ),
        GeneralSettingKeys.PRIVACY_HIDE_TIME_ZONE to BooleanLens(
            { it.privacy.isHideTimeZone },
            { s, v -> s.copy(privacy = s.privacy.copy(isHideTimeZone = v)) },
        ),
        GeneralSettingKeys.PRIVACY_INCOGNITO_KEYBOARD to BooleanLens(
            { it.privacy.isIncognitoKeyboardEnabled },
            { s, v -> s.copy(privacy = s.privacy.copy(isIncognitoKeyboardEnabled = v)) },
        ),
        GeneralSettingKeys.DEBUG_LOGGING to BooleanLens(
            { it.debugging.isDebugLoggingEnabled },
            { s, v -> s.copy(debugging = s.debugging.copy(isDebugLoggingEnabled = v)) },
        ),
        GeneralSettingKeys.SYNC_DEBUG_LOGGING to BooleanLens(
            { it.debugging.isSyncLoggingEnabled },
            { s, v -> s.copy(debugging = s.debugging.copy(isSyncLoggingEnabled = v)) },
        ),
        GeneralSettingKeys.SENSITIVE_LOGGING to BooleanLens(
            { it.debugging.isSensitiveLoggingEnabled },
            { s, v -> s.copy(debugging = s.debugging.copy(isSensitiveLoggingEnabled = v)) },
        ),
        GeneralSettingKeys.VOLUME_NAVIGATION to BooleanLens(
            { it.interaction.useVolumeKeysForNavigation },
            { s, v -> s.interaction { copy(useVolumeKeysForNavigation = v) } },
        ),
    )

    private val strings: Map<String, StringLens> = mapOf(
        GeneralSettingKeys.THEME to StringLens(
            { appThemeToString(it.display.coreSettings.appTheme) },
            { s, v -> s.core { copy(appTheme = stringToAppTheme(v)) } },
        ),
        GeneralSettingKeys.MESSAGE_COMPOSE_THEME to StringLens(
            { subThemeToString(it.display.coreSettings.messageComposeTheme) },
            { s, v -> s.core { copy(messageComposeTheme = stringToSubTheme(v)) } },
        ),
        GeneralSettingKeys.MESSAGE_VIEW_THEME to StringLens(
            { subThemeToString(it.display.coreSettings.messageViewTheme) },
            { s, v -> s.core { copy(messageViewTheme = stringToSubTheme(v)) } },
        ),
        GeneralSettingKeys.SPLIT_VIEW_MODE to StringLens(
            { it.display.coreSettings.splitViewMode.name },
            { s, v -> s.core { copy(splitViewMode = SplitViewMode.valueOf(v.uppercase())) } },
        ),
        GeneralSettingKeys.ANIMATIONS to StringLens(
            { animationPreferenceToString(it.display.visualSettings.animationPreference) },
            { s, v -> s.visual { copy(animationPreference = stringToAnimationPreference(v)) } },
        ),
        GeneralSettingKeys.MESSAGE_LIST_PREVIEW_LINES to StringLens(
            { it.display.visualSettings.messageListSettings.previewLines.toString() },
            { s, v -> s.messageList { copy(previewLines = v.toInt()) } },
        ),
        GeneralSettingKeys.MESSAGE_LIST_DATE_TIME_FORMAT to StringLens(
            { it.display.visualSettings.messageListSettings.dateTimeFormat.toString() },
            { s, v -> s.messageList { copy(dateTimeFormat = MessageListDateTimeFormat.valueOf(v)) } },
        ),
        GeneralSettingKeys.MESSAGE_LIST_DENSITY to StringLens(
            { it.display.visualSettings.messageListSettings.uiDensity.toString() },
            { s, v -> s.messageList { copy(uiDensity = UiDensity.valueOf(v)) } },
        ),
        GeneralSettingKeys.MESSAGE_VIEW_BODY_CONTENT_TYPE to StringLens(
            { it.display.visualSettings.bodyContentType.name },
            { s, v -> s.visual { copy(bodyContentType = BodyContentType.valueOf(v)) } },
        ),
        GeneralSettingKeys.NOTIFICATION_QUICK_DELETE to StringLens(
            { it.notification.notificationQuickDeleteBehaviour.name },
            { s, _ -> s }, // Read only here: the preference is an Android notification setting.
        ),
        GeneralSettingKeys.LOCK_SCREEN_NOTIFICATION_VISIBILITY to StringLens(
            { it.notification.lockScreenNotificationVisibility.name },
            { s, v ->
                s.copy(
                    notification = s.notification.copy(
                        lockScreenNotificationVisibility = LockScreenNotificationVisibility.valueOf(v),
                    ),
                )
            },
        ),
        GeneralSettingKeys.QUIET_TIME_STARTS to StringLens(
            { it.notification.quietTimeStarts },
            { s, v -> s.copy(notification = s.notification.copy(quietTimeStarts = v)) },
        ),
        GeneralSettingKeys.QUIET_TIME_ENDS to StringLens(
            { it.notification.quietTimeEnds },
            { s, v -> s.copy(notification = s.notification.copy(quietTimeEnds = v)) },
        ),
        GeneralSettingKeys.SWIPE_ACTION_RIGHT to StringLens(
            { swipeActionToString(it.interaction.swipeActions.rightAction) },
            { s, v -> s.interaction { copy(swipeActions = swipeActions.copy(rightAction = stringToSwipeAction(v))) } },
        ),
        GeneralSettingKeys.SWIPE_ACTION_LEFT to StringLens(
            { swipeActionToString(it.interaction.swipeActions.leftAction) },
            { s, v -> s.interaction { copy(swipeActions = swipeActions.copy(leftAction = stringToSwipeAction(v))) } },
        ),
        GeneralSettingKeys.POST_REMOVE_NAVIGATION to StringLens(
            { it.interaction.messageViewPostRemoveNavigation },
            { s, v -> s.interaction { copy(messageViewPostRemoveNavigation = v) } },
        ),
        GeneralSettingKeys.POST_MARK_AS_UNREAD_NAVIGATION to StringLens(
            { it.interaction.messageViewPostMarkAsUnreadNavigation.name },
            { s, v ->
                s.interaction { copy(messageViewPostMarkAsUnreadNavigation = PostMarkAsUnreadNavigation.valueOf(v)) }
            },
        ),
    )
}

private fun GeneralSettings.core(change: DisplayCoreSettings.() -> DisplayCoreSettings) =
    copy(display = display.copy(coreSettings = display.coreSettings.change()))

private fun GeneralSettings.inbox(change: DisplayInboxSettings.() -> DisplayInboxSettings) =
    copy(display = display.copy(inboxSettings = display.inboxSettings.change()))

private fun GeneralSettings.visual(change: DisplayVisualSettings.() -> DisplayVisualSettings) =
    copy(display = display.copy(visualSettings = display.visualSettings.change()))

private fun GeneralSettings.messageList(change: DisplayMessageListSettings.() -> DisplayMessageListSettings) =
    visual { copy(messageListSettings = messageListSettings.change()) }

private fun GeneralSettings.interaction(change: InteractionSettings.() -> InteractionSettings) =
    copy(interaction = interaction.change())
