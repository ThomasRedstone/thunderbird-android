package net.thunderbird.app.ubuntutouch

import kotlinx.coroutines.runBlocking
import net.thunderbird.app.ubuntutouch.settings.UtGeneralPreferences
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.notification.api.LockscreenNotificationAppearance
import net.thunderbird.feature.notification.api.content.AuthenticationErrorNotification
import net.thunderbird.feature.notification.api.content.CertificateErrorNotification
import net.thunderbird.feature.notification.api.content.MailNotification
import net.thunderbird.feature.notification.api.content.Notification
import net.thunderbird.feature.notification.api.content.SystemNotification

/** The account problems the sync engine reports, posted as cards and cleared again when the problem goes away. */
internal interface AccountErrorNotifier {
    fun authenticationError(account: AccountId, incoming: Boolean)
    fun clearAuthenticationError(account: AccountId, incoming: Boolean)
    fun certificateError(account: AccountId, incoming: Boolean)
    fun clearCertificateError(account: AccountId, incoming: Boolean)
    fun sendFailed(account: AccountId)
    fun clearSendFailed(account: AccountId)

    companion object {
        val None = object : AccountErrorNotifier {
            override fun authenticationError(account: AccountId, incoming: Boolean) = Unit
            override fun clearAuthenticationError(account: AccountId, incoming: Boolean) = Unit
            override fun certificateError(account: AccountId, incoming: Boolean) = Unit
            override fun clearCertificateError(account: AccountId, incoming: Boolean) = Unit
            override fun sendFailed(account: AccountId) = Unit
            override fun clearSendFailed(account: AccountId) = Unit
        }
    }
}

/**
 * Thunderbird's own [AuthenticationErrorNotification], [CertificateErrorNotification] and
 * [MailNotification.SendFailed] texts as Postal cards, one card per account and problem so a repeat replaces the
 * earlier one. The cards leave the launcher emblem alone. Which text shows follows Thunderbird's lock screen setting:
 * only Public and SenderNames ([LockscreenNotificationAppearance]) show the full text; otherwise the lock screen form
 * is used, and None posts nothing. The send failure's cause is never shown: it can quote the server's reply, which
 * may name an address.
 */
internal class PostalAccountErrorNotifier(
    private val postal: PostalClient,
    private val accountName: (AccountId) -> String?,
    private val appearance: () -> LockscreenNotificationAppearance = { LockscreenNotificationAppearance.MessageCount },
) : AccountErrorNotifier {
    override fun authenticationError(account: AccountId, incoming: Boolean) = post(account) { name ->
        AuthenticationErrorNotification(account, name, ACCOUNT_NUMBER, incoming)
    }

    override fun certificateError(account: AccountId, incoming: Boolean) = post(account) { name ->
        CertificateErrorNotification(account, name, ACCOUNT_NUMBER, incoming)
    }

    override fun sendFailed(account: AccountId) = post(account) {
        // No cause: see the class comment.
        MailNotification.SendFailed(account, IllegalStateException("none")).copy(contentText = null)
    }

    override fun clearAuthenticationError(account: AccountId, incoming: Boolean) =
        clear(authenticationTag(account, incoming))

    override fun clearCertificateError(account: AccountId, incoming: Boolean) =
        clear(certificateTag(account, incoming))

    override fun clearSendFailed(account: AccountId) = clear(sendFailedTag(account))

    private fun post(account: AccountId, build: suspend (accountName: String) -> Notification) {
        val visibility = appearance()
        if (visibility == LockscreenNotificationAppearance.None) return
        // A broken notification service, or an account that is gone, must never fail the sync that found the problem.
        @Suppress("TooGenericExceptionCaught")
        try {
            val name = accountName(account) ?: return
            val notification = runBlocking { build(name) }
            val shown = if (visibility.showsFullText()) notification else notification.lockScreenForm()
            postal.post(
                PostalCard(
                    tagOf(notification, account),
                    shown.title,
                    shown.contentText.orEmpty(),
                    actions = listOfNotNull(linkOf(notification, account).toUrl()),
                ),
            )
        } catch (_: Exception) {
            // Best effort.
        }
    }

    private fun clear(tag: String) {
        @Suppress("TooGenericExceptionCaught")
        try {
            postal.clear(listOf(tag))
        } catch (_: Exception) {
            // Best effort.
        }
    }

    private fun LockscreenNotificationAppearance.showsFullText() =
        this == LockscreenNotificationAppearance.Public || this is LockscreenNotificationAppearance.SenderNames

    private fun Notification.lockScreenForm(): Notification =
        (this as? SystemNotification)?.asLockscreenNotification()?.notification ?: this

    private fun tagOf(notification: Notification, account: AccountId) = when (notification) {
        is AuthenticationErrorNotification -> authenticationTag(account, notification.isIncomingServerError)
        is CertificateErrorNotification -> certificateTag(account, notification.isIncomingServerError)
        else -> sendFailedTag(account)
    }

    private companion object {
        // Required by the notification model; the tap target is the link, which names the account.
        const val ACCOUNT_NUMBER = 0

        // Authentication and certificate problems open the server settings of the side that failed; a send failure
        // opens the Outbox, where the unsent message waits.
        fun linkOf(notification: Notification, account: AccountId): AppLink = when (notification) {
            is AuthenticationErrorNotification -> AppLink.ServerSettings(account, !notification.isIncomingServerError)
            is CertificateErrorNotification -> AppLink.ServerSettings(account, !notification.isIncomingServerError)
            else -> AppLink.Outbox(account)
        }

        fun authenticationTag(account: AccountId, incoming: Boolean) = "auth-error-${side(incoming)}-$account"
        fun certificateTag(account: AccountId, incoming: Boolean) = "cert-error-${side(incoming)}-$account"
        fun sendFailedTag(account: AccountId) = "send-failed-$account"
        fun side(incoming: Boolean) = if (incoming) "in" else "out"
    }
}

/** Posts through Lomiri's Postal on the phone; the desktop build has nothing to post to. */
internal fun accountErrorNotifier(
    isUbuntuTouch: Boolean,
    preferences: UtGeneralPreferences,
    accounts: UtAccountManager,
): AccountErrorNotifier =
    if (isUbuntuTouch) {
        PostalAccountErrorNotifier(
            DbusPostalClient(currentAppId()),
            accountName = { accounts.findById(it)?.displayName },
            appearance = { preferences.lockScreenNotificationVisibility.value.toAppearance() },
        )
    } else {
        AccountErrorNotifier.None
    }
