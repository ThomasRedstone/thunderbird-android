package net.thunderbird.feature.search.legacy

import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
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
}
