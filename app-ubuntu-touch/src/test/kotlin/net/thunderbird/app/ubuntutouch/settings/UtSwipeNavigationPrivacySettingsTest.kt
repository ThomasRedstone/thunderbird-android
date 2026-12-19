package net.thunderbird.app.ubuntutouch.settings

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import net.thunderbird.core.common.action.SwipeAction
import net.thunderbird.core.common.action.SwipeActions
import net.thunderbird.core.preference.interaction.INTERACTION_SETTINGS_DEFAULT_SWIPE_ACTION
import net.thunderbird.core.preference.interaction.PostRemoveNavigation
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderRefileVisibility
import net.thunderbird.feature.settings.general.GeneralSettingKeys
import net.thunderbird.feature.settings.general.refileActionKey
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UtSwipeNavigationPrivacySettingsTest {
    @get:Rule val directory = TemporaryFolder()

    private val path get() = directory.root.toPath().resolve("general-settings")

    @Test
    fun `a settings file from before these options reads Thunderbird's defaults and keeps its unknown keys`() {
        Files.writeString(path, "theme=DARK\nconfirmDelete=true\nfutureKey=kept\n")

        val preferences = UtGeneralPreferences(path)

        val list = preferences.messageList.value
        assertThat(list.swipeActions).isEqualTo(INTERACTION_SETTINGS_DEFAULT_SWIPE_ACTION)
        assertThat(list.postRemoveNavigation).isEqualTo(PostRemoveNavigation.ReturnToMessageList)
        assertThat(list.refileVisibility).isEqualTo(ReaderRefileVisibility())
        assertThat(preferences.privacy.value).isEqualTo(UtPrivacySettings())
        assertThat(list.confirmDelete).isEqualTo(true)

        preferences.setMessageList(list.copy(postRemoveNavigation = PostRemoveNavigation.ShowNextMessage))
        preferences.setPrivacy(UtPrivacySettings(hideUserAgent = true))
        assertThat(Files.readString(path)).contains("futureKey=kept")
    }

    @Test
    fun `swipe actions, post remove navigation, refile buttons and privacy survive a restart`() {
        val chosen = UtMessageListSettings(
            swipeActions = SwipeActions(leftAction = SwipeAction.Delete, rightAction = SwipeAction.ToggleStar),
            postRemoveNavigation = PostRemoveNavigation.ShowPreviousMessage,
            refileVisibility = ReaderRefileVisibility(delete = false, archive = true, move = true),
        )
        UtGeneralPreferences(path).apply {
            setMessageList(chosen)
            setPrivacy(UtPrivacySettings(hideUserAgent = true, hideTimeZone = true))
        }

        val reopened = UtGeneralPreferences(path)

        assertThat(reopened.messageList.value).isEqualTo(chosen)
        assertThat(reopened.privacy.value).isEqualTo(UtPrivacySettings(hideUserAgent = true, hideTimeZone = true))
    }

    @Test
    fun `an unreadable value reads as the default`() {
        Files.writeString(path, "swipeActionLeft=Nonsense\nmessageViewPostRemoveNavigation=Elsewhere\n")

        val list = UtGeneralPreferences(path).messageList.value

        assertThat(list.swipeActions).isEqualTo(INTERACTION_SETTINGS_DEFAULT_SWIPE_ACTION)
        assertThat(list.postRemoveNavigation).isEqualTo(PostRemoveNavigation.ReturnToMessageList)
    }

    @Test
    fun `the new rows are visible and the general settings manager writes them through to the file`() = runTest {
        val preferences = UtGeneralPreferences(path)
        val manager = UtPreferencesGeneralSettingsManager(preferences)

        listOf(
            GeneralSettingKeys.SWIPE_ACTION_LEFT,
            GeneralSettingKeys.SWIPE_ACTION_RIGHT,
            GeneralSettingKeys.POST_REMOVE_NAVIGATION,
            refileActionKey(GeneralSettingKeys.RefileAction.DELETE),
            refileActionKey(GeneralSettingKeys.RefileAction.ARCHIVE),
            refileActionKey(GeneralSettingKeys.RefileAction.MOVE),
            GeneralSettingKeys.PRIVACY_HIDE_USER_AGENT,
            GeneralSettingKeys.PRIVACY_HIDE_TIME_ZONE,
        ).forEach { assertThat(UT_GENERAL_SETTING_KEYS.contains(it)).isEqualTo(true) }

        val config = manager.getConfig()
        manager.save(
            config.copy(
                interaction = config.interaction.copy(
                    swipeActions = SwipeActions(SwipeAction.Spam, SwipeAction.Archive),
                    messageViewPostRemoveNavigation = PostRemoveNavigation.ShowNextMessage.name,
                ),
                privacy = config.privacy.copy(isHideTimeZone = true),
            ),
        )

        assertThat(preferences.messageList.value.swipeActions)
            .isEqualTo(SwipeActions(SwipeAction.Spam, SwipeAction.Archive))
        assertThat(preferences.messageList.value.postRemoveNavigation).isEqualTo(PostRemoveNavigation.ShowNextMessage)
        assertThat(preferences.privacy.value).isEqualTo(UtPrivacySettings(hideTimeZone = true))
        assertThat(manager.getConfig().privacy.isHideTimeZone).isEqualTo(true)
    }
}
