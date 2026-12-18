package net.thunderbird.app.ubuntutouch

import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderRole
import net.thunderbird.feature.search.legacy.LocalMessageSearch
import net.thunderbird.feature.search.legacy.LocalMessageSearchType
import net.thunderbird.feature.search.legacy.SearchAccount
import net.thunderbird.feature.search.legacy.UnifiedFolderSelection

/** Thunderbird's own definition of the unified inbox: the Inbox role in every account (`SearchAccount`). */
internal fun unifiedInboxSearch(): LocalMessageSearch =
    SearchAccount.createUnifiedInboxSearch(title = "Unified Inbox", detail = "").relatedSearch

/** The special-folder role a unified search selects in every account, or null for any other search. */
internal fun LocalMessageSearch.unifiedRole(): FolderRole? =
    ((type as? LocalMessageSearchType.Unified)?.folder as? UnifiedFolderSelection.Special)?.role

/**
 * UT adapter that runs a unified [search] over the cached stores: the folder of the search's role in each account,
 * filtered by [query] and merged by date. Every hit keeps its own account and folder, so actions on it go to the
 * account that owns the message. An account without that folder contributes nothing.
 */
internal fun LiveMailRepository.unifiedMessages(
    search: LocalMessageSearch,
    accounts: List<AccountId>,
    query: String,
    checkActive: () -> Unit,
): List<CachedMailHit> {
    val role = search.unifiedRole() ?: return emptyList()
    return accounts.distinct().flatMap { account ->
        checkActive()
        val folder = folderWithRole(account, role) ?: return@flatMap emptyList()
        search(account, folder.id, query, checkActive).map { CachedMailHit(account, folder, it) }
    }.sortedWith(
        compareBy<CachedMailHit> { it.message.effectiveDate == null }
            .thenByDescending { it.message.effectiveDate ?: 0L },
    ).also { checkActive() }
}

/** Thunderbird shows the unified inbox from two accounts on (`UnifiedInboxConfigurator`). */
internal fun unifiedInboxAvailable(accountCount: Int): Boolean = accountCount >= 2
