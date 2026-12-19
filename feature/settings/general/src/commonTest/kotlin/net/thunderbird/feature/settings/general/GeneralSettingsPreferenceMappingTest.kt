package net.thunderbird.feature.settings.general

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import assertk.assertions.isTrue
import kotlin.test.Test
import net.thunderbird.core.common.action.SwipeAction
import net.thunderbird.core.preference.AppTheme
import net.thunderbird.core.preference.SubTheme
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListDateTimeFormat
import net.thunderbird.core.preference.display.visualSettings.message.list.UiDensity

class GeneralSettingsPreferenceMappingTest {
    private val manager = InMemoryGeneralSettingsManager()
    private val mapping = GeneralSettingsPreferenceMapping(manager)

    @Test
    fun `unhandled keys are reported as such`() {
        assertThat(mapping.getBoolean("enable_telemetry")).isNull()
        assertThat(mapping.putBoolean("enable_telemetry", true)).isFalse()
        assertThat(mapping.getString("language")).isNull()
        assertThat(mapping.putString("message_list_subject_font", "3")).isFalse()
        assertThat(mapping.getInt("message_view_content_font_slider")).isNull()
        assertThat(mapping.getStringSet("other")).isNull()
        assertThat(mapping.putStringSet("other", emptySet())).isFalse()
    }

    @Test
    fun `defaults read as Thunderbird's defaults`() {
        assertThat(mapping.getString(GeneralSettingKeys.THEME)).isEqualTo("follow_system")
        assertThat(mapping.getString(GeneralSettingKeys.MESSAGE_VIEW_THEME)).isEqualTo("global")
        assertThat(mapping.getString(GeneralSettingKeys.MESSAGE_LIST_PREVIEW_LINES)).isEqualTo("2")
        assertThat(mapping.getBoolean(GeneralSettingKeys.MESSAGE_VIEW_AUTOFIT_WIDTH)).isEqualTo(true)
        assertThat(mapping.getBoolean(GeneralSettingKeys.MESSAGE_LIST_SHOW_CONTACT_PICTURE)).isEqualTo(true)
    }

    @Test
    fun `every boolean key round trips through the settings`() {
        for (key in mapping.booleanKeys) {
            val before = mapping.getBoolean(key)!!
            assertThat(mapping.putBoolean(key, !before)).isTrue()
            assertThat(mapping.getBoolean(key)).isEqualTo(!before)
        }
    }

    @Test
    fun `quiet time preference is the inverse of the stored value`() {
        mapping.putBoolean(GeneralSettingKeys.DISABLE_NOTIFICATIONS_DURING_QUIET_TIME, true)

        assertThat(manager.getConfig().notification.isNotificationDuringQuietTimeEnabled).isFalse()
    }

    @Test
    fun `strings are stored as typed values`() {
        mapping.putString(GeneralSettingKeys.THEME, "dark")
        mapping.putString(GeneralSettingKeys.MESSAGE_COMPOSE_THEME, "light")
        mapping.putString(GeneralSettingKeys.MESSAGE_LIST_DENSITY, UiDensity.Compact.toString())
        mapping.putString(GeneralSettingKeys.MESSAGE_LIST_DATE_TIME_FORMAT, MessageListDateTimeFormat.ISO.toString())
        mapping.putString(GeneralSettingKeys.MESSAGE_LIST_PREVIEW_LINES, "4")
        mapping.putString(GeneralSettingKeys.SWIPE_ACTION_LEFT, "delete")
        mapping.putString(GeneralSettingKeys.SWIPE_ACTION_RIGHT, "toggle_star")

        val settings = manager.getConfig()
        assertThat(settings.display.coreSettings.appTheme).isEqualTo(AppTheme.DARK)
        assertThat(settings.display.coreSettings.messageComposeTheme).isEqualTo(SubTheme.LIGHT)
        assertThat(settings.display.visualSettings.messageListSettings.uiDensity).isEqualTo(UiDensity.Compact)
        assertThat(settings.display.visualSettings.messageListSettings.dateTimeFormat)
            .isEqualTo(MessageListDateTimeFormat.ISO)
        assertThat(settings.display.visualSettings.messageListSettings.previewLines).isEqualTo(4)
        assertThat(settings.interaction.swipeActions.leftAction).isEqualTo(SwipeAction.Delete)
        assertThat(settings.interaction.swipeActions.rightAction).isEqualTo(SwipeAction.ToggleStar)
        assertThat(mapping.getString(GeneralSettingKeys.THEME)).isEqualTo("dark")
        assertThat(mapping.getString(GeneralSettingKeys.SWIPE_ACTION_LEFT)).isEqualTo("delete")
    }

    @Test
    fun `unknown choices are refused`() {
        assertFailure { mapping.putString(GeneralSettingKeys.THEME, "purple") }.isInstanceOf<IllegalArgumentException>()
        assertFailure {
            mapping.putString(GeneralSettingKeys.SWIPE_ACTION_LEFT, "fly")
        }.isInstanceOf<IllegalArgumentException>()
    }

    @Test
    fun `contact name colour is an int`() {
        mapping.putInt(GeneralSettingKeys.MESSAGE_LIST_CONTACT_NAME_COLOR, 0x123456)

        assertThat(mapping.getInt(GeneralSettingKeys.MESSAGE_LIST_CONTACT_NAME_COLOR)).isEqualTo(0x123456)
    }

    @Test
    fun `confirm actions are a set of the six confirmations`() {
        assertThat(mapping.getStringSet(GeneralSettingKeys.CONFIRM_ACTIONS)).isEqualTo(
            setOf("delete_notif", "discard", "mark_all_read"),
        )

        mapping.putStringSet(GeneralSettingKeys.CONFIRM_ACTIONS, setOf("delete", "spam"))

        val interaction = manager.getConfig().interaction
        assertThat(interaction.isConfirmDelete).isTrue()
        assertThat(interaction.isConfirmSpam).isTrue()
        assertThat(interaction.isConfirmDeleteStarred).isFalse()
        assertThat(interaction.isConfirmDiscardMessage).isFalse()
        assertThat(mapping.getStringSet(GeneralSettingKeys.CONFIRM_ACTIONS)).isEqualTo(setOf("delete", "spam"))
    }

    @Test
    fun `visible refile actions are stored on the visual settings`() {
        assertThat(mapping.getStringSet(GeneralSettingKeys.MESSAGE_VIEW_VISIBLE_REFILE_ACTIONS))
            .isEqualTo(setOf("delete"))

        mapping.putStringSet(GeneralSettingKeys.MESSAGE_VIEW_VISIBLE_REFILE_ACTIONS, setOf("archive", "move"))

        assertThat(mapping.getStringSet(GeneralSettingKeys.MESSAGE_VIEW_VISIBLE_REFILE_ACTIONS))
            .isEqualTo(setOf("archive", "move"))
    }
}
