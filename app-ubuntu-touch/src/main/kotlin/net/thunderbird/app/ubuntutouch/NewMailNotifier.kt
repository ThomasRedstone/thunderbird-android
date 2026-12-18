package net.thunderbird.app.ubuntutouch

import kotlinx.coroutines.runBlocking
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.notification.api.LockscreenNotificationAppearance
import net.thunderbird.feature.notification.api.NotificationGroup
import net.thunderbird.feature.notification.api.NotificationGroupKey
import net.thunderbird.feature.notification.api.content.MailNotification

/** What a foreground sync reports when it finds new mail. */
internal fun interface NewMailNotifier {
    /** [count] messages arrived in [account] (named [accountName]) during one sync; never called with 0. */
    fun newMail(account: AccountId, accountName: String, count: Int)

    companion object {
        val None = NewMailNotifier { _, _, _ -> }
    }
}

/** One Lomiri notification card. Carries no sender, subject or preview text by construction. */
internal data class PostalCard(val tag: String, val summary: String, val body: String, val counter: Int)

/** The D-Bus boundary: tests use a fake, the device uses [DbusPostalClient]. */
internal fun interface PostalClient {
    fun post(card: PostalCard)
}

/**
 * Thunderbird's notification model, applied to Ubuntu Touch. The card text is Thunderbird's own
 * [MailNotification.NewMailSummaryMail] (per-account count title, account name body), grouped by account.
 *
 * Privacy follows Thunderbird's [LockscreenNotificationAppearance]. The default, [LockscreenNotificationAppearance
 * .MessageCount], shows account name and count only. Sync reports counts, not message content, so the content
 * variants ([LockscreenNotificationAppearance.Public], [LockscreenNotificationAppearance.SenderNames]) degrade to
 * the count form rather than leak anything.
 */
internal class PostalNewMailNotifier(
    private val postal: PostalClient,
    private val appearance: () -> LockscreenNotificationAppearance = { LockscreenNotificationAppearance.MessageCount },
    private val appName: String = "Mail",
) : NewMailNotifier {
    override fun newMail(account: AccountId, accountName: String, count: Int) {
        if (count <= 0) return
        val card = when (appearance()) {
            LockscreenNotificationAppearance.None -> return

            LockscreenNotificationAppearance.AppName -> PostalCard(tag(account), appName, "", count)

            else -> {
                val summary = runBlocking { summary(account, accountName, count) }
                PostalCard(tag(account), summary.title, summary.contentText.orEmpty(), count)
            }
        }
        // A broken notification service must never fail the sync that found the mail.
        @Suppress("TooGenericExceptionCaught")
        try {
            postal.post(card)
        } catch (_: Exception) {
            // Best effort.
        }
    }

    private suspend fun summary(account: AccountId, accountName: String, count: Int) =
        MailNotification.NewMailSummaryMail(
            accountId = account,
            accountDisplayName = accountName,
            messagesNotificationChannelSuffix = account.toString(),
            newMessageCount = count,
            additionalMessagesCount = 0,
            group = NotificationGroup(NotificationGroupKey(tag(account)), appName),
        )

    // One card per account: a later sync replaces the earlier card.
    private fun tag(account: AccountId) = "new-mail-$account"
}
