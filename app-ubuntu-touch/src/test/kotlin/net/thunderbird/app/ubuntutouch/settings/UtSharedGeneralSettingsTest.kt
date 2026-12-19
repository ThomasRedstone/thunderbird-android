package net.thunderbird.app.ubuntutouch.settings

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import java.nio.file.Files
import net.thunderbird.core.preference.AppTheme
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListDateTimeFormat
import net.thunderbird.core.preference.display.visualSettings.message.list.UiDensity
import net.thunderbird.core.ui.setting.SettingValue
import net.thunderbird.feature.settings.general.GeneralSettingKeys
import net.thunderbird.feature.settings.general.GeneralSettingsDefinitions
import net.thunderbird.feature.settings.general.GeneralSettingsPreferenceMapping
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UtSharedGeneralSettingsTest {
    @get:Rule val directory = TemporaryFolder()

    private val path get() = directory.root.toPath().resolve("general-settings")

    private fun definitions(preferences: UtGeneralPreferences) = GeneralSettingsDefinitions(
        GeneralSettingsPreferenceMapping(UtPreferencesGeneralSettingsManager(preferences)),
    ) { it.key }

    private fun UtGeneralPreferences.rows() = definitions(this).settings(UT_GENERAL_SETTING_KEYS)
        .filterIsInstance<SettingValue<*>>()

    @Test
    fun `earlier Ubuntu Touch keys move to Thunderbird's keys once`() {
        Files.writeString(
            path,
            "density=Compact\ndateFormat=ISO\nsenderAboveSubject=false\nshowStars=false\ntheme=DARK\n",
        )

        val migrated = UtGeneralPreferences(path)

        val expected = UtMessageListSettings(UiDensity.Compact, MessageListDateTimeFormat.ISO, false, false)
        assertThat(migrated.messageList.value).isEqualTo(expected)
        val text = Files.readString(path)
        assertThat(text).contains("messageListDensity=Compact")
        assertThat(text).contains("messageListDateTimeFormat=ISO")
        assertThat(text).contains("messageListSenderAboveSubject=false")
        assertThat(text).contains("messageListStars=false")
        assertThat(text).contains("theme=DARK")
        listOf("density=", "dateFormat=", "senderAboveSubject=", "showStars=").forEach { old ->
            assertThat(text.lines().none { it.startsWith(old) }).isTrue()
        }
        assertThat(UtGeneralPreferences(path).messageList.value).isEqualTo(expected)
        assertThat(Files.readString(path)).isEqualTo(text)
    }

    @Test
    fun `a value under Thunderbird's key wins over an earlier key`() {
        Files.writeString(path, "density=Compact\nmessageListDensity=Relaxed\n")

        val preferences = UtGeneralPreferences(path)

        assertThat(preferences.messageList.value.density).isEqualTo(UiDensity.Relaxed)
        assertThat(Files.readString(path).lines().none { it.startsWith("density=") }).isTrue()
    }

    @Test
    fun `the shared screen shows only what the file stores`() {
        val ids = UtGeneralPreferences(path).rows().map { it.id }

        assertThat(ids).contains(GeneralSettingKeys.THEME)
        assertThat(ids).contains("confirm_actions/delete")
        assertThat(ids).contains(GeneralSettingKeys.MESSAGE_LIST_PREVIEW_LINES)
        assertThat(ids).contains(GeneralSettingKeys.MESSAGE_LIST_SHOW_CORRESPONDENT_NAMES)
        assertThat(ids).contains(GeneralSettingKeys.MESSAGE_LIST_BACKGROUND_AS_UNREAD_INDICATOR)
        assertThat(ids).contains(GeneralSettingKeys.MESSAGE_LIST_SHOW_CONTACT_NAME)
        assertThat(ids).contains(GeneralSettingKeys.MESSAGE_LIST_SHOW_CONTACT_PICTURE)
        // Contact colour and colourize stay hidden: the UT list has no name colouring.
        assertThat(ids).doesNotContain(GeneralSettingKeys.MESSAGE_LIST_COLORIZE_MISSING_CONTACT_PICTURES)
        assertThat(ids).contains(GeneralSettingKeys.SHOW_STARRED_COUNT)
        assertThat(ids).contains(GeneralSettingKeys.SHOW_UNIFIED_INBOX)
        assertThat(ids).contains(GeneralSettingKeys.DRAWER_EXPAND_ALL_FOLDER)
        assertThat(ids).contains("confirm_actions/delete_starred")
        assertThat(ids).contains(GeneralSettingKeys.MESSAGE_VIEW_FIXED_WIDTH_FONT)
        // The Qt viewer has no overview mode, so auto-fit width is not offered.
        assertThat(ids).doesNotContain(GeneralSettingKeys.MESSAGE_VIEW_AUTOFIT_WIDTH)
        assertThat(ids).contains("confirm_actions/spam")
        assertThat(ids).contains("confirm_actions/mark_all_read")
        assertThat(ids).doesNotContain("confirm_actions/discard")
        assertThat(ids).doesNotContain(GeneralSettingKeys.LOCK_SCREEN_NOTIFICATION_VISIBILITY)
        assertThat(ids).contains(GeneralSettingKeys.QUIET_TIME_ENABLED)
        assertThat(ids).contains(GeneralSettingKeys.DISABLE_NOTIFICATIONS_DURING_QUIET_TIME)
        assertThat(ids).contains(GeneralSettingKeys.QUIET_TIME_STARTS)
        assertThat(ids).contains(GeneralSettingKeys.QUIET_TIME_ENDS)
    }

    @Test
    fun `changes made on the shared screen are stored in the Ubuntu Touch file`() {
        val preferences = UtGeneralPreferences(path)
        val definitions = definitions(preferences)

        fun change(id: String, edit: (SettingValue<*>) -> SettingValue<*>) {
            val row = preferences.rows().first { it.id == id }
            assertThat(definitions.apply(edit(row))).isTrue()
        }
        change(GeneralSettingKeys.THEME) {
            val select = it as SettingValue.Select
            select.copy(value = select.options.first { option -> option.id == "dark" })
        }
        change(GeneralSettingKeys.MESSAGE_LIST_DENSITY) {
            val select = it as SettingValue.Select
            select.copy(value = select.options.first { option -> option.id == UiDensity.Compact.name })
        }
        change(GeneralSettingKeys.THREADED_VIEW) { (it as SettingValue.Switch).copy(value = false) }
        change("confirm_actions/delete") { (it as SettingValue.Switch).copy(value = true) }
        change("confirm_actions/spam") { (it as SettingValue.Switch).copy(value = true) }
        change("confirm_actions/mark_all_read") { (it as SettingValue.Switch).copy(value = false) }

        val reopened = UtGeneralPreferences(path)
        assertThat(reopened.theme.value).isEqualTo(AppTheme.DARK)
        assertThat(reopened.messageList.value.density).isEqualTo(UiDensity.Compact)
        assertThat(reopened.messageList.value.groupConversations).isFalse()
        assertThat(reopened.messageList.value.confirmDelete).isTrue()
        assertThat(reopened.messageList.value.confirmDeleteStarred).isFalse()
        assertThat(reopened.messageList.value.confirmSpam).isTrue()
        assertThat(reopened.messageList.value.confirmMarkAllRead).isFalse()
    }

    @Test
    fun `the drawer options default as described and are stored under Thunderbird's keys`() {
        val preferences = UtGeneralPreferences(path)
        assertThat(preferences.drawer.value).isEqualTo(UtDrawerSettings(true, false, false))
        val definitions = definitions(preferences)
        fun toggle(id: String) {
            val row = preferences.rows().first { it.id == id } as SettingValue.Switch
            assertThat(definitions.apply(row.copy(value = !row.value))).isTrue()
        }

        toggle(GeneralSettingKeys.SHOW_STARRED_COUNT)
        toggle(GeneralSettingKeys.SHOW_UNIFIED_INBOX)
        toggle(GeneralSettingKeys.DRAWER_EXPAND_ALL_FOLDER)

        val text = Files.readString(path)
        assertThat(text).contains("showStarredCount=true")
        assertThat(text).contains("showUnifiedInbox=false")
        assertThat(text).contains("drawerExpandAllFolder=true")
        assertThat(UtGeneralPreferences(path).drawer.value).isEqualTo(UtDrawerSettings(false, true, true))
        // The message list options are untouched.
        assertThat(UtGeneralPreferences(path).messageList.value).isEqualTo(UtMessageListSettings())
    }

    @Test
    fun `the fixed width font is off by default and is stored under Thunderbird's key`() {
        val preferences = UtGeneralPreferences(path)
        assertThat(preferences.messageList.value.fixedWidthFont).isFalse()
        val row = preferences.rows().first { it.id == GeneralSettingKeys.MESSAGE_VIEW_FIXED_WIDTH_FONT }
        assertThat(definitions(preferences).apply((row as SettingValue.Switch).copy(value = true))).isTrue()

        assertThat(Files.readString(path)).contains("messageViewFixedWidthFont=true")
        assertThat(UtGeneralPreferences(path).messageList.value.fixedWidthFont).isTrue()
        // The other options are left as they were.
        assertThat(UtGeneralPreferences(path).messageList.value.copy(fixedWidthFont = false))
            .isEqualTo(UtMessageListSettings())
    }

    @Test
    fun `quiet time rows show Thunderbird's defaults and are stored under its keys`() {
        val preferences = UtGeneralPreferences(path)
        val rows = preferences.rows().associateBy { it.id }
        assertThat((rows.getValue(GeneralSettingKeys.QUIET_TIME_ENABLED) as SettingValue.Switch).value).isFalse()
        assertThat((rows.getValue(GeneralSettingKeys.QUIET_TIME_STARTS) as SettingValue.Text).value).isEqualTo("21:00")
        assertThat((rows.getValue(GeneralSettingKeys.QUIET_TIME_ENDS) as SettingValue.Text).value).isEqualTo("7:00")
        // Thunderbird's "Disable notifications" is on by default: notifications stay on unless the user turns it on.
        assertThat(
            (rows.getValue(GeneralSettingKeys.DISABLE_NOTIFICATIONS_DURING_QUIET_TIME) as SettingValue.Switch).value,
        ).isFalse()

        val definitions = definitions(preferences)
        assertThat(
            definitions.apply(
                (rows.getValue(GeneralSettingKeys.QUIET_TIME_ENABLED) as SettingValue.Switch).copy(value = true),
            ),
        ).isTrue()
        assertThat(
            definitions.apply(
                (rows.getValue(GeneralSettingKeys.DISABLE_NOTIFICATIONS_DURING_QUIET_TIME) as SettingValue.Switch)
                    .copy(value = true),
            ),
        ).isTrue()
        assertThat(
            definitions.apply(
                (rows.getValue(GeneralSettingKeys.QUIET_TIME_STARTS) as SettingValue.Text).copy(value = "22:30"),
            ),
        ).isTrue()
        assertThat(
            definitions.apply(
                (rows.getValue(GeneralSettingKeys.QUIET_TIME_ENDS) as SettingValue.Text).copy(value = "06:45"),
            ),
        ).isTrue()

        assertThat(UtGeneralPreferences(path).quietTime.value)
            .isEqualTo(UtQuietTime(enabled = true, starts = "22:30", ends = "06:45", notificationsDuring = false))
    }

    @Test
    fun `a quiet time that is not a time of day is refused and not stored`() {
        val preferences = UtGeneralPreferences(path)
        val row = preferences.rows().first { it.id == GeneralSettingKeys.QUIET_TIME_STARTS } as SettingValue.Text
        assertThat(row.validate("25:00")).isNotNull()
        assertThat(row.validate("9pm")).isNotNull()
        assertThat(row.validate("21:00")).isNull()
        assertThat(definitions(preferences).apply(row.copy(value = "9pm"))).isFalse()
        assertThat(UtGeneralPreferences(path).quietTime.value.starts).isEqualTo("21:00")
    }
}
