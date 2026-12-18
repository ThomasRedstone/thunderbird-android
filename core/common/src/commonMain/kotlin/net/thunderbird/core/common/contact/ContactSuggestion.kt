package net.thunderbird.core.common.contact

/** A recipient candidate from an address book, independent of the platform that supplied it. */
data class ContactSuggestion(
    val name: String?,
    val emailAddress: String,
    val starred: Boolean = false,
    val timesContacted: Int = 0,
    val sortKey: String? = null,
) {
    override fun toString(): String = "ContactSuggestion(redacted)"
}

/** Platform address book searched by recipient autocomplete. Read-only. */
interface ContactSuggestionSource {
    /** Contacts whose name or address contains [query], best first, at most [limit]. */
    suspend fun suggest(query: String, limit: Int = DEFAULT_SUGGESTION_LIMIT): List<ContactSuggestion>

    companion object {
        const val DEFAULT_SUGGESTION_LIMIT = 10
    }
}
