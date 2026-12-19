package net.thunderbird.app.ubuntutouch

import java.text.Normalizer
import java.util.Locale
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.search.legacy.LocalMessageSearch
import net.thunderbird.feature.search.legacy.quickMessageSearch

/** Literal, case-insensitive AND search. Only decoded viewable plain text is searched, never MIME attachments. */
internal fun searchCachedMail(
    repository: LiveMailRepository,
    account: AccountId,
    folder: String,
    query: String,
    checkActive: () -> Unit,
): List<MailSummary> {
    require(query.length <= MAX_SEARCH_LENGTH) { "Search is too long" }
    val terms = normalizedSearchText(query).split(Regex("\\s+")).filter { it.isNotEmpty() }
    checkActive()
    val messages = repository.messages(account, folder)
    if (terms.isEmpty()) return messages
    return messages.filter { summary ->
        checkActive()
        val headers = normalizedSearchText("${summary.subject}\n${summary.sender}")
        if (terms.all { it in headers }) {
            true
        } else {
            val content = repository.content(account, folder, summary.id)
            val body = if (content.plainText) normalizedSearchText(content.body) else ""
            terms.all { it in headers || it in body }
        }
    }.also { checkActive() }
}

internal const val MAX_SEARCH_LENGTH = 512
private fun normalizedSearchText(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFC).lowercase(Locale.ROOT)

internal data class CachedMailHit(val account: AccountId, val folder: MailFolder, val message: MailSummary) {
    override fun toString(): String = "CachedMailHit(redacted)"
}

/** Keep folder/UID identity together; a UID is meaningful only inside its owning mailbox. */
internal fun LiveMailRepository.searchAccount(
    account: AccountId,
    query: String,
    checkActive: () -> Unit,
): List<CachedMailHit> {
    checkActive()
    require(query.length <= MAX_SEARCH_LENGTH)
    return searchStored(quickMessageSearch(query, account), listOf(account), query, checkActive)
}

/** Fallback for stores that cannot run [search] themselves: the literal search of each folder of each account. */
internal fun searchFolderByFolder(
    repository: LiveMailRepository,
    search: LocalMessageSearch,
    accounts: List<AccountId>,
    query: String,
    checkActive: () -> Unit,
): List<CachedMailHit> {
    val named = search.accountIds
    val targets = if (search.searchAllAccounts()) accounts else accounts.filter { it in named }
    return targets.distinct().flatMap { account ->
        repository.folders(account).flatMap { folder ->
            checkActive()
            repository.search(account, folder.id, query, checkActive).map { CachedMailHit(account, folder, it) }
        }
    }.also { checkActive() }
}

/** [UNIFIED_INBOX] lists every account's Inbox together, as Thunderbird's unified inbox does. */
internal enum class CachedSearchScope { FOLDER, ACCOUNT, ALL_ACCOUNTS, UNIFIED_INBOX }

/** Scopes whose rows come from several accounts, each row carrying its own account. */
internal val CachedSearchScope.spansAccounts: Boolean
    get() = this == CachedSearchScope.ALL_ACCOUNTS || this == CachedSearchScope.UNIFIED_INBOX

/** Thunderbird's "Search everywhere": one search with no account named, so it covers every account. */
internal fun LiveMailRepository.searchAccounts(
    accounts: List<AccountId>,
    query: String,
    checkActive: () -> Unit,
): List<CachedMailHit> {
    checkActive()
    require(query.length <= MAX_SEARCH_LENGTH)
    return searchStored(quickMessageSearch(query), accounts, query, checkActive)
}
