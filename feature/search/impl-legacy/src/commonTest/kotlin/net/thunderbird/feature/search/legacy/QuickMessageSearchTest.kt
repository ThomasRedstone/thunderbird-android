package net.thunderbird.feature.search.legacy

import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.folder.FolderIdFactory
import net.thunderbird.feature.search.legacy.api.MessageSearchField
import net.thunderbird.feature.search.legacy.api.SearchAttribute
import net.thunderbird.feature.search.legacy.sql.SqlWhereClause
import org.junit.Test

class QuickMessageSearchTest {
    @Test
    fun `searches every header field and the contents for the trimmed text`() {
        val testSubject = quickMessageSearch("  invoice ")

        assertThat(testSubject.isManualSearch).isTrue()
        assertThat(testSubject.leafSet.map { it.condition!!.field }).containsExactlyInAnyOrder(
            MessageSearchField.SENDER,
            MessageSearchField.TO,
            MessageSearchField.CC,
            MessageSearchField.BCC,
            MessageSearchField.SUBJECT,
            MessageSearchField.MESSAGE_CONTENTS,
        )
        assertThat(testSubject.leafSet.map { it.condition!!.value }.toSet()).isEqualTo(setOf("invoice"))
        assertThat(testSubject.leafSet.map { it.condition!!.attribute }.toSet())
            .isEqualTo(setOf(SearchAttribute.CONTAINS))
    }

    @Test
    fun `builds one OR over the fields with the text as arguments`() {
        val clause = SqlWhereClause.Builder().withConditions(quickMessageSearch("a b").conditions).build()

        assertThat(clause.selectionArgs).isEqualTo(
            listOf("%a b%", "%a b%", "%a b%", "%a b%", "%a b%", "a b"),
        )
        assertThat(clause.selection.contains("messages_fulltext")).isTrue()
    }

    @Test
    fun `searches every account when no account is given`() {
        val testSubject = quickMessageSearch("invoice")

        assertThat(testSubject.searchAllAccounts()).isTrue()
        assertThat(testSubject.folderIds).isEmpty()
    }

    @Test
    fun `an account limits the search to it and its folders stay open`() {
        val account = AccountIdFactory.create()

        val testSubject = quickMessageSearch("invoice", account)

        assertThat(testSubject.accountIds).isEqualTo(setOf(account))
        assertThat(testSubject.folderIds).isEmpty()
    }

    @Test
    fun `a folder limits the search of an account to it`() {
        val account = AccountIdFactory.create()

        val folderId = FolderIdFactory.create()

        val testSubject = quickMessageSearch("invoice", account, folderId = folderId)

        assertThat(testSubject.accountIds).isEqualTo(setOf(account))
        assertThat(testSubject.folderIds).isEqualTo(listOf(folderId))
    }

    @Test
    fun `a folder without an account is ignored as Thunderbird does`() {
        assertThat(quickMessageSearch("invoice", folderId = FolderIdFactory.create()).folderIds).isEmpty()
    }
}
