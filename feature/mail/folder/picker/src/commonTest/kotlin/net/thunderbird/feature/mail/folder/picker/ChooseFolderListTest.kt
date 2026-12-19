package net.thunderbird.feature.mail.folder.picker

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import kotlin.test.Test
import net.thunderbird.feature.mail.folder.FolderType

class ChooseFolderListTest {
    private val inbox = FolderChoice(1L, "Inbox", FolderType.INBOX)
    private val outbox = FolderChoice(2L, "Outbox", FolderType.OUTBOX)
    private val archive = FolderChoice(3L, "Archive", FolderType.ARCHIVE)
    private val projects = FolderChoice(4L, "Work Projects")
    private val fresh = FolderChoice(5L, "Fresh", isReady = false)
    private val all = listOf(inbox, outbox, archive, projects, fresh)

    @Test
    fun `visible drops the outbox and the folder being left`() {
        assertThat(ChooseFolderList.visible(all, currentFolderId = 1L))
            .containsExactly(archive, projects, fresh)
    }

    @Test
    fun `visible keeps every folder but the outbox when there is no current folder`() {
        assertThat(ChooseFolderList.visible(all, currentFolderId = null))
            .containsExactly(inbox, archive, projects, fresh)
    }

    @Test
    fun `recent lists the named folders in order and skips ones that are gone`() {
        assertThat(ChooseFolderList.recent(all, listOf(4L, 99L, 3L))).containsExactly(projects, archive)
    }

    @Test
    fun `blank query keeps the list`() {
        assertThat(ChooseFolderList.filter(all, "")).isEqualTo(all)
        assertThat(ChooseFolderList.filter(all, null)).isEqualTo(all)
    }

    @Test
    fun `filter matches any word case-insensitively`() {
        assertThat(ChooseFolderList.filter(all, "ARCH proj")).containsExactly(archive, projects)
        assertThat(ChooseFolderList.filter(all, "  ")).isEmpty()
    }

    @Test
    fun `filter uses the platform normaliser`() {
        assertThat(ChooseFolderList.filter(all, "INBOX", normalize = { it })).isEmpty()
    }

    @Test
    fun `selectable offers only ready folders`() {
        assertThat(ChooseFolderList.selectable(all)).containsExactly(inbox, outbox, archive, projects)
    }

    @Test
    fun `indexOf finds a listed folder only`() {
        assertThat(ChooseFolderList.indexOf(all, 3L)).isEqualTo(2)
        assertThat(ChooseFolderList.indexOf(all, 99L)).isNull()
        assertThat(ChooseFolderList.indexOf(all, null)).isNull()
    }

    @Test
    fun `hidden folders are left out unless asked for`() {
        val secret = FolderChoice(6L, "Secret", isHidden = true)
        val list = listOf(inbox, secret)
        assertThat(ChooseFolderList.withHidden(list, showHidden = false)).containsExactly(inbox)
        assertThat(ChooseFolderList.withHidden(list, showHidden = true)).containsExactly(inbox, secret)
        assertThat(ChooseFolderList.hasHidden(list)).isTrue()
        assertThat(ChooseFolderList.hasHidden(all)).isFalse()
    }
}
