package net.thunderbird.app.ubuntutouch.settings

import assertk.assertThat
import assertk.assertions.isEqualTo
import java.nio.file.Files
import net.thunderbird.core.preference.LockScreenNotificationVisibility
import net.thunderbird.core.preference.display.visualSettings.message.list.DisplayMessageListSettings
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListDateTimeFormat
import net.thunderbird.core.preference.display.visualSettings.message.list.UiDensity
import net.thunderbird.core.preference.notification.NotificationPreference
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UtPreferenceManagersTest {
    @get:Rule val directory = TemporaryFolder()

    private val path get() = directory.root.toPath().resolve("general-settings")

    @Test
    fun `keys written by earlier versions still read through Thunderbird's managers`() {
        Files.writeString(
            path,
            "density=Compact\ndateFormat=ISO\nsenderAboveSubject=false\nlockScreenNotificationVisibility=EVERYTHING\n",
        )
        val preferences = UtGeneralPreferences(path)
        assertThat(UtMessageListPreferencesManager(preferences).getConfig()).isEqualTo(
            DisplayMessageListSettings(uiDensity = UiDensity.Compact, dateTimeFormat = MessageListDateTimeFormat.ISO),
        )
        assertThat(UtNotificationPreferenceManager(preferences).getConfig().lockScreenNotificationVisibility)
            .isEqualTo(LockScreenNotificationVisibility.EVERYTHING)
    }

    @Test
    fun `saving through the managers survives a restart and keeps the UT only options`() {
        val preferences = UtGeneralPreferences(path)
        preferences.setMessageList(UtMessageListSettings(senderAboveSubject = false, showStars = false))
        UtMessageListPreferencesManager(preferences).save(
            DisplayMessageListSettings(uiDensity = UiDensity.Relaxed, dateTimeFormat = MessageListDateTimeFormat.Full),
        )
        UtNotificationPreferenceManager(preferences).save(
            NotificationPreference(lockScreenNotificationVisibility = LockScreenNotificationVisibility.NOTHING),
        )
        val reopened = UtGeneralPreferences(path)
        assertThat(reopened.messageList.value).isEqualTo(
            UtMessageListSettings(
                density = UiDensity.Relaxed,
                dateTimeFormat = MessageListDateTimeFormat.Full,
                senderAboveSubject = false,
                showStars = false,
            ),
        )
        assertThat(reopened.lockScreenNotificationVisibility.value).isEqualTo(LockScreenNotificationVisibility.NOTHING)
    }
}
