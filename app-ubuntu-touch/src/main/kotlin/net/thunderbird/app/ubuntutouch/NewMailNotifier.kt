package net.thunderbird.app.ubuntutouch

import com.fsck.k9.backend.api.BackendStorage
import kotlinx.coroutines.runBlocking
import net.thunderbird.app.ubuntutouch.settings.UtGeneralPreferences
import net.thunderbird.core.preference.LockScreenNotificationVisibility
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.notification.api.LockscreenNotificationAppearance
import net.thunderbird.feature.notification.api.NotificationGroup
import net.thunderbird.feature.notification.api.NotificationGroupKey
import net.thunderbird.feature.notification.api.content.MailNotification

/** What a foreground sync reports when it finds new mail. */
internal fun interface NewMailNotifier {
    /** [count] messages arrived in [account] (named [accountName]) during one sync; never called with 0. */
    fun newMail(account: AccountId, accountName: String, count: Int)

    /** The user opened [account]'s inbox: drop its posted card and its share of the emblem count. */
    fun clear(account: AccountId) = Unit

    companion object {
        val None = NewMailNotifier { _, _, _ -> }
    }
}

/** One Lomiri notification card. Carries no sender, subject or preview text by construction. */
internal data class PostalCard(val tag: String, val summary: String, val body: String, val counter: Int)

/** The D-Bus boundary: tests use a fake, the device uses [DbusPostalClient]. */
internal fun interface PostalClient {
    fun post(card: PostalCard)

    /** Removes the persistent cards with these [tags] (Postal ClearPersistent). */
    fun clear(tags: List<String>) = Unit

    /** Sets the launcher emblem count; 0 hides it (Postal SetCounter). */
    fun setCounter(count: Int) = Unit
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
    // What each account currently has posted; the emblem shows the total.
    private val pending = mutableMapOf<AccountId, Int>()

    override fun newMail(account: AccountId, accountName: String, count: Int) {
        if (count <= 0) return
        val card = when (appearance()) {
            LockscreenNotificationAppearance.None -> return

            LockscreenNotificationAppearance.AppName -> PostalCard(tag(account), appName, "", total(account, count))

            else -> {
                val summary = runBlocking { summary(account, accountName, count) }
                PostalCard(tag(account), summary.title, summary.contentText.orEmpty(), total(account, count))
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

    @Synchronized
    override fun clear(account: AccountId) {
        // Always ask Postal: cards outlive this process, so the in-memory count may not know about them.
        pending.remove(account)
        // Best effort, like posting.
        @Suppress("TooGenericExceptionCaught")
        try {
            postal.clear(listOf(tag(account)))
            postal.setCounter(pending.values.sum())
        } catch (_: Exception) {
            // A broken notification service must never fail opening the inbox.
        }
    }

    @Synchronized
    private fun total(account: AccountId, count: Int): Int {
        pending[account] = count
        return pending.values.sum()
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

/** Thunderbird's lock screen setting as the notifier's appearance. Sync gives counts only, so content degrades. */
internal fun LockScreenNotificationVisibility.toAppearance(): LockscreenNotificationAppearance = when (this) {
    LockScreenNotificationVisibility.EVERYTHING -> LockscreenNotificationAppearance.Public
    LockScreenNotificationVisibility.SENDERS -> LockscreenNotificationAppearance.SenderNames("")
    LockScreenNotificationVisibility.MESSAGE_COUNT -> LockscreenNotificationAppearance.MessageCount
    LockScreenNotificationVisibility.APP_NAME -> LockscreenNotificationAppearance.AppName
    LockScreenNotificationVisibility.NOTHING -> LockscreenNotificationAppearance.None
}

/**
 * Whether a folder has completed a sync before. Thunderbird's own old/new flag (UID at or below the highest known)
 * calls everything new while that is still 0, so the first sync of an account or of an empty inbox would announce
 * mail that was already there.
 */
internal interface FolderBaseline {
    fun isEstablished(folder: String): Boolean
    fun establish(folder: String)

    companion object {
        val Established = object : FolderBaseline {
            override fun isEstablished(folder: String) = true
            override fun establish(folder: String) = Unit
        }
    }
}

/** The baseline kept as a folder extra in the UT message store, next to Thunderbird's own folder state. */
internal class StoredFolderBaseline(private val storage: BackendStorage) : FolderBaseline {
    override fun isEstablished(folder: String): Boolean = try {
        storage.getFolder(folder).getFolderExtraNumber(BASELINE_KEY) != null
    } catch (_: IllegalStateException) {
        false // Folder not stored yet: nothing has synced.
    }

    override fun establish(folder: String) = storage.getFolder(folder).setFolderExtraNumber(BASELINE_KEY, 1)

    private companion object {
        const val BASELINE_KEY = "utNewMailBaseline"
    }
}

/** Posts through Lomiri's Postal on the phone; the desktop build has nothing to post to. */
internal fun newMailNotifier(isUbuntuTouch: Boolean, preferences: UtGeneralPreferences): NewMailNotifier =
    if (isUbuntuTouch) {
        PostalNewMailNotifier(
            DbusPostalClient(currentAppId()),
            appearance = { preferences.lockScreenNotificationVisibility.value.toAppearance() },
        )
    } else {
        NewMailNotifier.None
    }
