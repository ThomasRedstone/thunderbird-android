package com.fsck.k9.controller

import app.k9mail.legacy.message.controller.MessageReference
import com.fsck.k9.mailstore.SyncLocalFolder
import com.fsck.k9.mailstore.SyncLocalMessage
import net.thunderbird.feature.account.AccountId

/**
 * The user-visible notifications the sync engine raises. Android implements this with `NotificationController`;
 * other hosts supply their own.
 */
@Suppress("TooManyFunctions")
interface SyncNotifier {
    fun showCertificateErrorNotification(accountId: AccountId, incoming: Boolean)
    fun clearCertificateErrorNotifications(accountId: AccountId, incoming: Boolean)
    fun showAuthenticationErrorNotification(accountId: AccountId, incoming: Boolean)
    fun clearAuthenticationErrorNotification(accountId: AccountId, incoming: Boolean)
    fun showSendingNotification(accountId: AccountId)
    fun clearSendingNotification(accountId: AccountId)
    fun showSendFailedNotification(accountId: AccountId, exception: Exception)
    fun clearSendFailedNotification(accountId: AccountId)
    fun showFetchingMailNotification(accountId: AccountId, folder: SyncLocalFolder)
    fun showEmptyFetchingMailNotification(accountId: AccountId)
    fun clearFetchingMailNotification(accountId: AccountId)
    fun restoreNewMailNotifications(accounts: List<AccountId>)
    fun addNewMailNotification(accountId: AccountId, message: SyncLocalMessage, silent: Boolean)
    fun removeNewMailNotification(accountId: AccountId, messageReference: MessageReference)
    fun clearNewMailNotifications(accountId: AccountId, selector: (List<MessageReference>) -> List<MessageReference>)
    fun clearNewMailNotifications(accountId: AccountId, clearNewMessageState: Boolean)
}
