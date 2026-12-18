package net.thunderbird.feature.account.settings.impl.ui.fetchingMail

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlin.test.Test
import net.thunderbird.core.ui.setting.SettingValue
import net.thunderbird.feature.account.settings.impl.resources.SettingsStrings
import org.jetbrains.compose.resources.StringResource

internal class AccountSyncIntervalSettingTest {
    private val resources = object : SettingsStrings {
        override fun stringResource(resourceId: StringResource): String = "String for $resourceId"
        override fun stringResource(resourceId: StringResource, vararg formatArgs: Any?): String =
            stringResource(resourceId)
    }
    private val testSubject = AccountSyncIntervalSetting(resources, FetchingMailSettingsOptionsMapper(resources))

    @Test
    fun `setting offers Thunderbird's poll frequencies and shows the current one`() {
        val setting = testSubject.setting(minutes = 30)

        assertThat(setting.id).isEqualTo(FetchingMailSettingsId.FOLDER_POLL_FREQUENCY)
        assertThat(setting.value.id).isEqualTo("30")
        assertThat(setting.options.map { it.id }).isEqualTo(
            listOf("-1", "15", "30", "60", "120", "180", "360", "720", "1440"),
        )
    }

    @Test
    fun `an interval without an option shows as never`() {
        assertThat(testSubject.setting(minutes = 0).value.id).isEqualTo("-1")
    }

    @Test
    fun `minutes reads the chosen option and ignores other settings`() {
        val chosen = testSubject.setting(minutes = 15).copy(value = testSubject.setting(minutes = 120).value)

        assertThat(testSubject.minutes(chosen)).isEqualTo(120)
        assertThat(testSubject.minutes(SettingValue.Switch("other", { "x" }, value = true))).isNull()
    }
}
