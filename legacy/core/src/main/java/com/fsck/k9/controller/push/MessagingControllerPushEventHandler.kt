package com.fsck.k9.controller.push

import com.fsck.k9.controller.MessagingController
import net.thunderbird.feature.account.AccountId

/**
 * Routes push events to [MessagingController].
 */
internal class MessagingControllerPushEventHandler(
    private val messagingController: MessagingController,
) : PushEventHandler {
    override fun synchronizeMailboxBlocking(accountId: AccountId, folderServerId: String) {
        messagingController.synchronizeMailboxBlocking(accountId, folderServerId)
    }

    override fun handleException(accountId: AccountId, exception: Exception?) {
        messagingController.handleException(accountId, exception)
    }
}
