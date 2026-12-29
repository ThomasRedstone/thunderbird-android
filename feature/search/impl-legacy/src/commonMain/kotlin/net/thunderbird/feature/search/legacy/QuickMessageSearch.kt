package net.thunderbird.feature.search.legacy

import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderId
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
 *
 * Like Thunderbird's search dialog, [accountId] limits it to one account (none searches every account, which is
 * what "Search everywhere" runs) and [folderId], only with an account, to one of its folders.
 */
fun quickMessageSearch(query: String, accountId: AccountId? = null, folderId: FolderId? = null): LocalMessageSearch =
    LocalMessageSearch().apply {
        isManualSearch = true
        val text = query.trim()
        for (field in QUICK_SEARCH_FIELDS) {
            or(SearchCondition(field, SearchAttribute.CONTAINS, text))
        }
        if (accountId != null) {
            addAccountId(accountId)
            // Searches started from a folder list name an account but no folder.
            if (folderId != null) addAllowedFolder(folderId)
        }
    }
