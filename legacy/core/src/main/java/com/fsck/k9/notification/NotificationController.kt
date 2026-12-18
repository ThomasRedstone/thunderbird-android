package com.fsck.k9.notification

import app.k9mail.legacy.message.controller.MessageReference
import com.fsck.k9.controller.SyncNotifier
import com.fsck.k9.mailstore.AndroidSyncLocalFolder
import com.fsck.k9.mailstore.LocalMessage
import com.fsck.k9.mailstore.SyncLocalFolder
import com.fsck.k9.mailstore.SyncLocalMessage
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.feature.account.AccountId

private const val TAG = "NotificationController"

class NotificationController internal constructor(
    private val certificateErrorNotificationController: CertificateErrorNotificationController,
    private val authenticationErrorNotificationController: AuthenticationErrorNotificationController,
    private val syncNotificationController: SyncNotificationController,
    private val sendFailedNotificationController: SendFailedNotificationController,
    private val newMailNotificationController: NewMailNotificationController,
    private val logger: Logger,
) : SyncNotifier {
    override fun showCertificateErrorNotification(accountId: AccountId, incoming: Boolean) {
        certificateErrorNotificationController.showCertificateErrorNotification(accountId, incoming)
    }

    override fun clearCertificateErrorNotifications(accountId: AccountId, incoming: Boolean) {
        certificateErrorNotificationController.clearCertificateErrorNotifications(accountId, incoming)
    }

    override fun showAuthenticationErrorNotification(accountId: AccountId, incoming: Boolean) {
        authenticationErrorNotificationController.showAuthenticationErrorNotification(accountId, incoming)
    }

    override fun clearAuthenticationErrorNotification(accountId: AccountId, incoming: Boolean) {
        authenticationErrorNotificationController.clearAuthenticationErrorNotification(accountId, incoming)
    }

    override fun showSendingNotification(accountId: AccountId) {
        syncNotificationController.showSendingNotification(accountId)
    }

    override fun clearSendingNotification(accountId: AccountId) {
        syncNotificationController.clearSendingNotification(accountId)
    }

    override fun showSendFailedNotification(accountId: AccountId, exception: Exception) {
        sendFailedNotificationController.showSendFailedNotification(accountId, exception)
    }

    override fun clearSendFailedNotification(accountId: AccountId) {
        sendFailedNotificationController.clearSendFailedNotification(accountId)
    }

    override fun showFetchingMailNotification(accountId: AccountId, folder: SyncLocalFolder) {
        syncNotificationController.showFetchingMailNotification(
            accountId,
            (folder as AndroidSyncLocalFolder).localFolder,
        )
    }

    override fun showEmptyFetchingMailNotification(accountId: AccountId) {
        syncNotificationController.showEmptyFetchingMailNotification(accountId)
    }

    override fun clearFetchingMailNotification(accountId: AccountId) {
        syncNotificationController.clearFetchingMailNotification(accountId)
    }

    override fun restoreNewMailNotifications(accounts: List<AccountId>) {
        newMailNotificationController.restoreNewMailNotifications(accounts)
    }

    override fun addNewMailNotification(accountId: AccountId, message: SyncLocalMessage, silent: Boolean) {
        logger.verbose(TAG) {
            "Creating notification for message ${message.accountId}:${message.syncFolder.databaseId}:${message.uid}"
        }

        newMailNotificationController.addNewMailNotification(accountId, message as LocalMessage, silent)
    }

    override fun removeNewMailNotification(accountId: AccountId, messageReference: MessageReference) {
        logger.verbose(TAG) { "Removing notification for message $messageReference" }

        newMailNotificationController.removeNewMailNotifications(accountId, clearNewMessageState = true) {
            listOf(messageReference)
        }
    }

    override fun clearNewMailNotifications(
        accountId: AccountId,
        selector: (List<MessageReference>) -> List<MessageReference>,
    ) {
        logger.verbose(TAG) { "Removing some notifications for account $accountId" }

        newMailNotificationController.removeNewMailNotifications(accountId, clearNewMessageState = false, selector)
    }

    override fun clearNewMailNotifications(accountId: AccountId, clearNewMessageState: Boolean) {
        logger.verbose(TAG) { "Removing all notifications for account $accountId" }

        newMailNotificationController.clearNewMailNotifications(accountId, clearNewMessageState)
    }
}
