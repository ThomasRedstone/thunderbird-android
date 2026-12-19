package net.thunderbird.feature.search.legacy

import net.thunderbird.feature.search.legacy.api.MessageSearchField
import net.thunderbird.feature.search.legacy.api.SearchAttribute
import net.thunderbird.feature.search.legacy.api.SearchCondition

/** The fields the message list's search box looks in, in Thunderbird's order. */
val QUICK_SEARCH_FIELDS: List<MessageSearchField> = listOf(
    MessageSearchField.SENDER,
    MessageSearchField.TO,
    MessageSearchField.CC,
    MessageSearchField.BCC,
    MessageSearchField.SUBJECT,
    MessageSearchField.MESSAGE_CONTENTS,
)

/**
 * The search Thunderbird runs for text typed into the message list's search box: [query] (trimmed) in the sender,
 * to, cc, bcc, subject or message contents of a message.
 */
fun quickMessageSearch(query: String): LocalMessageSearch = LocalMessageSearch().apply {
    isManualSearch = true
    val text = query.trim()
    for (field in QUICK_SEARCH_FIELDS) {
        or(SearchCondition(field, SearchAttribute.CONTAINS, text))
    }
}
