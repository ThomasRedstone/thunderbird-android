package net.thunderbird.feature.mail.message.list.domain.usecase

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import kotlin.test.Test
import net.thunderbird.core.common.action.SwipeAction
import net.thunderbird.core.common.action.SwipeActions
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory

class SwipeActionAccountTest {
    private val defaults = SwipeActions(SwipeAction.ToggleRead, SwipeAction.ToggleSelection)
    private val archive = SwipeActions(SwipeAction.Archive, SwipeAction.Archive)

    @Test
    fun `no accounts gives no swipe actions`() {
        assertThat(buildSwipeActions(defaults, emptyList(), false)).isEmpty()
    }

    @Test
    fun `non archive defaults pass through for every account`() {
        val one = account()
        val two = account(pop3 = true)

        val result = buildSwipeActions(defaults, listOf(one, two), true)

        assertThat(result).isEqualTo(mapOf(one.id to defaults, two.id to defaults))
    }

    @Test
    fun `archive is kept when the account has an archive folder`() {
        val one = account(archive = true)
        assertThat(buildSwipeActions(archive, listOf(one), false)[one.id]).isEqualTo(archive)
    }

    @Test
    fun `archive is disabled for pop3 even with an archive folder and setup prompt`() {
        val one = account(pop3 = true, archive = true)
        val disabled = SwipeActions(SwipeAction.ArchiveDisabled, SwipeAction.ArchiveDisabled)
        assertThat(buildSwipeActions(archive, listOf(one), true)[one.id]).isEqualTo(disabled)
    }

    @Test
    fun `archive without folder offers setup when prompting and is disabled otherwise`() {
        val one = account()
        val setup = SwipeActions(SwipeAction.ArchiveSetupArchiveFolder, SwipeAction.ArchiveSetupArchiveFolder)
        val disabled = SwipeActions(SwipeAction.ArchiveDisabled, SwipeAction.ArchiveDisabled)

        assertThat(buildSwipeActions(archive, listOf(one), true)[one.id]).isEqualTo(setup)
        assertThat(buildSwipeActions(archive, listOf(one), false)[one.id]).isEqualTo(disabled)
    }

    private fun account(pop3: Boolean = false, archive: Boolean = false) = object : SwipeActionAccount {
        override val id: AccountId = AccountIdFactory.create()
        override val isPop3 = pop3
        override val hasArchiveFolder = archive
    }
}
