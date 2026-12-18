package net.thunderbird.feature.account.settings.impl.ui.folders

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlin.test.Test
import net.thunderbird.core.ui.setting.SettingValue
import net.thunderbird.feature.account.settings.impl.resources.SettingsStrings
import net.thunderbird.feature.mail.folder.FolderType
import org.jetbrains.compose.resources.StringResource

internal class SpecialFolderRolesSettingTest {
    private val resources = object : SettingsStrings {
        override fun stringResource(resourceId: StringResource): String = "String"
        override fun stringResource(resourceId: StringResource, vararg formatArgs: Any?): String =
            "String ${formatArgs.joinToString()}"
    }
    private val testSubject = SpecialFolderRolesSetting(resources)
    private val folders = listOf(RoleFolder("Archive", "Archive"), RoleFolder("Old", "Old mail"))

    private fun selects(roles: Map<FolderType, FolderRoleState> = emptyMap()) =
        testSubject.settings(folders, roles).filterIsInstance<SettingValue.Select>()

    @Test
    fun `offers the five roles in Thunderbird's order`() {
        assertThat(selects().map { it.id }).isEqualTo(
            listOf(
                "folder_role_archive",
                "folder_role_drafts",
                "folder_role_sent",
                "folder_role_spam",
                "folder_role_trash",
            ),
        )
    }

    @Test
    fun `a role without a choice shows the automatic option naming the selected folder`() {
        val archive = selects(mapOf(FolderType.ARCHIVE to FolderRoleState(null, "Archive"))).first()

        assertThat(archive.value.id).isEqualTo(SpecialFolderRolesSetting.AUTOMATIC)
        assertThat(archive.value.title()).isEqualTo("String Archive")
        assertThat(archive.options.map { it.id })
            .isEqualTo(listOf(SpecialFolderRolesSetting.AUTOMATIC, "Archive", "Old", SpecialFolderRolesSetting.NONE))
    }

    @Test
    fun `a chosen folder is shown as selected`() {
        val archive = selects(mapOf(FolderType.ARCHIVE to FolderRoleState("Old", "Archive"))).first()

        assertThat(archive.value.id).isEqualTo("Old")
    }

    @Test
    fun `a choice of a folder that is gone falls back to automatic`() {
        val archive = selects(mapOf(FolderType.ARCHIVE to FolderRoleState("Gone", null))).first()

        assertThat(archive.value.id).isEqualTo(SpecialFolderRolesSetting.AUTOMATIC)
    }

    @Test
    fun `choice maps a pick back to its role and folder`() {
        val picked = selects().first { it.id == "folder_role_trash" }
        val old = picked.copy(value = picked.options.first { it.id == "Old" })
        val auto = picked.copy(value = picked.options.first { it.id == SpecialFolderRolesSetting.AUTOMATIC })

        assertThat(testSubject.choice(old)).isEqualTo(FolderRoleChoice(FolderType.TRASH, "Old"))
        assertThat(testSubject.choice(auto)).isEqualTo(FolderRoleChoice(FolderType.TRASH, null))
        assertThat(testSubject.choice(SettingValue.Switch("other", { "x" }, value = true))).isNull()
    }
}
