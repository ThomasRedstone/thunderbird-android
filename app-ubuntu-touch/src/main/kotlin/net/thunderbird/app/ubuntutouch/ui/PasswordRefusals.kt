package net.thunderbird.app.ubuntutouch.ui

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.feature.account.AccountId

/** The prompt a refresh by hand gives, for a refusal the user did not ask to see. */
internal suspend fun Flow<AccountId>.offerPasswordUpdates(
    state: StateFlow<LiveMailState>,
    manager: UtAccountManager,
    show: (LiveMailState) -> Unit,
) = collect { refused ->
    if (manager.findById(refused)?.isOAuth == false) {
        val shown = state.first { !it.busy }
        if (shown.lists(refused)) show(shown.copy(notice = PASSWORD_REJECTED_NOTICE, passwordRejected = refused))
    }
}
