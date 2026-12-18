package net.thunderbird.core.common.contact

/** Order used by Thunderbird's recipient autocomplete: starred first, most contacted, then sort key. */
@Suppress("LongParameterList")
fun compareContactRank(
    leftStarred: Boolean,
    leftTimesContacted: Int,
    leftSortKey: String?,
    rightStarred: Boolean,
    rightTimesContacted: Int,
    rightSortKey: String?,
): Int {
    if (rightStarred != leftStarred) return if (rightStarred) 1 else -1
    val timesDiff = rightTimesContacted - leftTimesContacted
    if (timesDiff != 0) return timesDiff
    return when {
        leftSortKey == null && rightSortKey == null -> 0
        leftSortKey == null -> 1
        rightSortKey == null -> -1
        else -> leftSortKey.compareTo(rightSortKey, ignoreCase = true)
    }
}

val ContactSuggestionOrder: Comparator<ContactSuggestion> = Comparator { left, right ->
    compareContactRank(
        left.starred,
        left.timesContacted,
        left.sortKey,
        right.starred,
        right.timesContacted,
        right.sortKey,
    )
}

/** Thunderbird's recipient loader only offers ASCII addresses. */
fun isSupportedContactEmail(address: String): Boolean = address.isNotEmpty() && address.all { it.code < ASCII_LIMIT }

private const val ASCII_LIMIT = 128

/**
 * Filters [contacts] by [query] (case-insensitive substring of name or address), drops unsupported and duplicate
 * addresses (first occurrence wins, as in Thunderbird), orders them and keeps [limit].
 */
fun rankContactSuggestions(
    contacts: List<ContactSuggestion>,
    query: String,
    limit: Int = ContactSuggestionSource.DEFAULT_SUGGESTION_LIMIT,
): List<ContactSuggestion> {
    val needle = query.trim()
    if (needle.isEmpty() || limit <= 0) return emptyList()
    val seen = HashSet<String>()
    return contacts
        .filter { isSupportedContactEmail(it.emailAddress) }
        .filter {
            it.emailAddress.contains(needle, ignoreCase = true) || it.name?.contains(needle, ignoreCase = true) == true
        }
        .filter { seen.add(it.emailAddress.lowercase()) }
        .sortedWith(ContactSuggestionOrder)
        .take(limit)
}
