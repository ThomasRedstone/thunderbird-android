package com.fsck.k9.controller.push

import net.thunderbird.feature.account.AccountId

/**
 * What a push event leads to in the sync engine: synchronize the folder, or report a push failure.
 */
interface PushEventHandler {
    fun synchronizeMailboxBlocking(accountId: AccountId, folderServerId: String)

    fun handleException(accountId: AccountId, exception: Exception?)
}
