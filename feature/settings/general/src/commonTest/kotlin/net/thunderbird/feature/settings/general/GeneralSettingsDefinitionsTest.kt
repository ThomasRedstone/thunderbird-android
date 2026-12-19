package net.thunderbird.feature.settings.general

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isTrue
import kotlin.test.Test
import net.thunderbird.core.common.action.SwipeAction
import net.thunderbird.core.ui.setting.SettingDecoration
import net.thunderbird.core.ui.setting.SettingValue

class GeneralSettingsDefinitionsTest {
    private val manager = InMemoryGeneralSettingsManager()
    private val mapping = GeneralSettingsPreferenceMapping(manager)
    private val definitions = GeneralSettingsDefinitions(mapping) { it.key }

    @Test
    fun `all settings are grouped into Thunderbird's sections`() {
        val headers = definitions.settings().filterIsInstance<SettingDecoration.SectionHeader>()

        assertThat(headers.map { it.title() }).containsExactly(
            "display_preferences",
            "navigation_drawer_preferences",
            "accountlist_preferences",
            "messagelist_preferences",
            "messageview_preferences",
            "global_settings_confirm_actions_title",
            "general_settings_swipe_actions_title",
            "interaction_preferences",
            "global_settings_messageview_visible_refile_actions_title",
            "privacy_preferences",
            "notifications_title",
        )
    }

    @Test
    fun `rows the host cannot honour are left out together with empty sections`() {
        val visible = setOf(
            GeneralSettingKeys.THEME,
            GeneralSettingKeys.MESSAGE_LIST_DENSITY,
            GeneralSettingKeys.THREADED_VIEW,
        )

        val settings = definitions.settings(visible)

        assertThat(settings.map { it.id }).containsExactly(
            "header/display",
            "theme",
            "divider/message_list",
            "header/message_list",
            "message_list_density",
            "threaded_view",
        )
    }

    @Test
    fun `every shown key is handled by the mapping`() {
        val keys = definitions.settings().filterIsInstance<SettingValue<*>>()
            .map { it.id }
            .filterNot { it.startsWith("confirm_actions/") || it.startsWith("messageview_visible_refile_actions/") }

        keys.forEach { key ->
            val readable = mapping.getBoolean(key) != null || mapping.getString(key) != null
            assertThat(readable).isTrue()
        }
    }

    @Test
    fun `a select shows the stored choice and writes the chosen one`() {
        val select = definitions.settings().filterIsInstance<SettingValue.Select>()
            .first { it.id == GeneralSettingKeys.MESSAGE_LIST_DENSITY }
        assertThat(select.value.id).isEqualTo("Default")

        val relaxed = select.options.first { it.id == "Relaxed" }
        assertThat(definitions.apply(select.copy(value = relaxed))).isTrue()

        assertThat(mapping.getString(GeneralSettingKeys.MESSAGE_LIST_DENSITY)).isEqualTo("Relaxed")
    }

    @Test
    fun `a switch writes the boolean preference`() {
        val before = mapping.getBoolean(GeneralSettingKeys.THREADED_VIEW)
        assertThat(before).isNotNull()

        val switch = definitions.settings().filterIsInstance<SettingValue.Switch>()
            .first { it.id == GeneralSettingKeys.THREADED_VIEW }
        definitions.apply(switch.copy(value = !before!!))

        assertThat(mapping.getBoolean(GeneralSettingKeys.THREADED_VIEW)).isEqualTo(!before)
    }

    @Test
    fun `confirmations are one switch each over the confirm actions set`() {
        val switches = definitions.settings().filterIsInstance<SettingValue.Switch>()
            .filter { it.id.startsWith("confirm_actions/") }
        assertThat(switches.size).isEqualTo(6)

        val delete = switches.first { it.id == "confirm_actions/delete" }
        assertThat(definitions.apply(delete.copy(value = !delete.value))).isTrue()

        val confirmed = mapping.getStringSet(GeneralSettingKeys.CONFIRM_ACTIONS)!!
        assertThat(GeneralSettingKeys.ConfirmAction.DELETE in confirmed).isEqualTo(!delete.value)
        val others = switches.filterNot { it.id == delete.id }
        assertThat(others.all { it.value == (it.id.removePrefix("confirm_actions/") in confirmed) }).isTrue()
    }

    @Test
    fun `settings that are not ours are not applied`() {
        val foreign = SettingValue.Switch(id = "sharedSync", title = { "" }, value = true)

        assertThat(definitions.apply(foreign)).isFalse()
        assertThat(definitions.settings(emptySet()).size).isEqualTo(0)
    }

    @Test
    fun `confirmation switches are listed per action`() {
        val visible = setOf(
            confirmActionKey(GeneralSettingKeys.ConfirmAction.DELETE),
            confirmActionKey(GeneralSettingKeys.ConfirmAction.DELETE_STARRED),
        )

        val settings = definitions.settings(visible)

        assertThat(settings.map { it.id }).containsExactly(
            "header/confirm_actions",
            "confirm_actions/delete",
            "confirm_actions/delete_starred",
        )
    }

    @Test
    fun `swipe actions are selects over Thunderbird's swipe action names`() {
        val right = definitions.settings().filterIsInstance<SettingValue.Select>()
            .first { it.id == GeneralSettingKeys.SWIPE_ACTION_RIGHT }
        assertThat(right.value.id).isEqualTo("toggle_selection")

        assertThat(definitions.apply(right.copy(value = right.options.first { it.id == "delete" }))).isTrue()

        assertThat(manager.getConfig().interaction.swipeActions.rightAction).isEqualTo(SwipeAction.Delete)
    }

    @Test
    fun `the post remove navigation select writes the navigation name`() {
        val select = definitions.settings().filterIsInstance<SettingValue.Select>()
            .first { it.id == GeneralSettingKeys.POST_REMOVE_NAVIGATION }
        assertThat(select.options.map { it.id }).containsExactly(
            "ReturnToMessageList",
            "ShowPreviousMessage",
            "ShowNextMessage",
        )

        definitions.apply(select.copy(value = select.options.first { it.id == "ShowNextMessage" }))

        assertThat(manager.getConfig().interaction.messageViewPostRemoveNavigation).isEqualTo("ShowNextMessage")
    }

    @Test
    fun `visible message actions are one switch each over the refile actions set`() {
        val switches = definitions.settings().filterIsInstance<SettingValue.Switch>()
            .filter { it.id.startsWith("messageview_visible_refile_actions/") }
        assertThat(switches.size).isEqualTo(5)

        val spam = switches.first { it.id == refileActionKey(GeneralSettingKeys.RefileAction.SPAM) }
        assertThat(definitions.apply(spam.copy(value = !spam.value))).isTrue()

        val visible = mapping.getStringSet(GeneralSettingKeys.MESSAGE_VIEW_VISIBLE_REFILE_ACTIONS)!!
        assertThat(GeneralSettingKeys.RefileAction.SPAM in visible).isEqualTo(!spam.value)
    }

    @Test
    fun `the privacy switches write the hide user agent and time zone settings`() {
        val switches = definitions.settings().filterIsInstance<SettingValue.Switch>()
        val agent = switches.first { it.id == GeneralSettingKeys.PRIVACY_HIDE_USER_AGENT }
        val zone = switches.first { it.id == GeneralSettingKeys.PRIVACY_HIDE_TIME_ZONE }

        definitions.apply(agent.copy(value = true))
        definitions.apply(zone.copy(value = true))

        assertThat(manager.getConfig().privacy.isHideUserAgent).isTrue()
        assertThat(manager.getConfig().privacy.isHideTimeZone).isTrue()
    }
}
