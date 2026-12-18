package net.thunderbird.app.ubuntutouch.settings

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import net.thunderbird.core.preference.display.visualSettings.message.list.DisplayMessageListSettings
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListPreferencesManager
import net.thunderbird.core.preference.notification.NotificationPreference
import net.thunderbird.core.preference.notification.NotificationPreferenceManager

/**
 * Thunderbird's message list preference manager over the Ubuntu Touch `general-settings` file.
 *
 * Only density and date format exist in the file (under their original `density` and `dateFormat` keys); the other
 * [DisplayMessageListSettings] fields read as Thunderbird's defaults and are not stored, because the UT list has no
 * avatars, previews or name colouring. The UT only options (sender above subject, stars) are left as they are on save.
 */
internal class UtMessageListPreferencesManager(
    private val preferences: UtGeneralPreferences,
) : MessageListPreferencesManager {
    override fun save(config: DisplayMessageListSettings) {
        preferences.setMessageList(
            preferences.messageList.value.copy(density = config.uiDensity, dateTimeFormat = config.dateTimeFormat),
        )
    }

    override fun getConfig(): DisplayMessageListSettings = preferences.messageList.value.toCore()

    override fun getConfigFlow(): Flow<DisplayMessageListSettings> = preferences.messageList.map { it.toCore() }

    private fun UtMessageListSettings.toCore() = DisplayMessageListSettings(
        uiDensity = density,
        dateTimeFormat = dateTimeFormat,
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
        preferences.setLockScreenNotificationVisibility(config.lockScreenNotificationVisibility)
    }

    override fun getConfig(): NotificationPreference = NotificationPreference(
        lockScreenNotificationVisibility = preferences.lockScreenNotificationVisibility.value,
    )

    override fun getConfigFlow(): Flow<NotificationPreference> = preferences.lockScreenNotificationVisibility.map {
        NotificationPreference(lockScreenNotificationVisibility = it)
    }
}
