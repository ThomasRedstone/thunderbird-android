package com.fsck.k9.notification

import com.fsck.k9.mailstore.SyncLocalFolder
import com.fsck.k9.mailstore.SyncLocalMessage
import net.thunderbird.feature.account.AccountId

interface NotificationStrategy {

    fun shouldNotifyForMessage(
        accountId: AccountId,
        localFolder: SyncLocalFolder,
        message: SyncLocalMessage,
        isOldMessage: Boolean,
    ): Boolean
}
