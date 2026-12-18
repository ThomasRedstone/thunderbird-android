package com.fsck.k9.backend

import com.fsck.k9.backend.api.Backend
import net.thunderbird.feature.account.AccountId

/**
 * The part of the backend registry that push needs: look up an account's [Backend] and learn when it was replaced.
 */
interface PushBackendProvider {
    fun getBackend(accountId: AccountId): Backend

    fun addListener(listener: BackendChangedListener)
}

fun interface BackendChangedListener {
    fun onBackendChanged(accountId: AccountId)
}
