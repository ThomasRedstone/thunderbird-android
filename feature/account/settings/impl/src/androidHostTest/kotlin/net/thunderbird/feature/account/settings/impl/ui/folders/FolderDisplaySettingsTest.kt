package net.thunderbird.feature.account.settings.impl.ui.folders

import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlin.test.Test
import net.thunderbird.core.ui.setting.SettingValue
import net.thunderbird.feature.account.settings.impl.resources.SettingsStrings
import org.jetbrains.compose.resources.StringResource

internal class FolderDisplaySettingsTest {
    private val resources = object : SettingsStrings {
        override fun stringResource(resourceId: StringResource): String = "String"
        override fun stringResource(resourceId: StringResource, vararg formatArgs: Any?): String = "String"
    }
    private val testSubject = FolderDisplaySettings(resources)
    private val flags = FolderDisplayFlags(isInTopGroup = false, isVisible = true, isSyncEnabled = true)

    @Test
    fun `rows show the current flags`() {
        val rows = testSubject.settings(flags).filterIsInstance<SettingValue.Switch>()

        assertThat(rows.map { it.id to it.value }).isEqualTo(
            listOf(
                FolderDisplaySettings.IN_TOP_GROUP to false,
                FolderDisplaySettings.VISIBLE to true,
                FolderDisplaySettings.SYNC to true,
            ),
        )
    }

    @Test
    fun `a toggled row changes only its own flag`() {
        val rows = testSubject.settings(flags).filterIsInstance<SettingValue.Switch>()

        assertThat(testSubject.apply(flags, rows[0].copy(value = true))).isEqualTo(flags.copy(isInTopGroup = true))
        assertThat(testSubject.apply(flags, rows[1].copy(value = false))).isEqualTo(flags.copy(isVisible = false))
        assertThat(testSubject.apply(flags, rows[2].copy(value = false))).isEqualTo(flags.copy(isSyncEnabled = false))
    }

    @Test
    fun `an unrelated setting changes nothing`() {
        assertThat(testSubject.apply(flags, SettingValue.Switch("other", { "x" }, value = false))).isEqualTo(flags)
    }
}
