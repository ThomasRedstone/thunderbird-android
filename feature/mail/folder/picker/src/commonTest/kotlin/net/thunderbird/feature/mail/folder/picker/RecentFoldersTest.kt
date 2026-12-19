package net.thunderbird.feature.mail.folder.picker

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import kotlin.test.Test

class RecentFoldersTest {
    @Test
    fun `newest first, and a repeat moves up instead of appearing twice`() {
        val recent = RecentFolders<String, String>()
        recent.add("account", "A")
        recent.add("account", "B")
        recent.add("account", "A")
        assertThat(recent.get("account")).containsExactly("A", "B")
    }

    @Test
    fun `only the limit is kept`() {
        val recent = RecentFolders<String, String>(limit = 2)
        listOf("A", "B", "C").forEach { recent.add("account", it) }
        assertThat(recent.get("account")).containsExactly("C", "B")
    }

    @Test
    fun `accounts keep separate lists`() {
        val recent = RecentFolders<String, String>()
        recent.add("one", "A")
        assertThat(recent.get("two")).isEmpty()
    }
}
