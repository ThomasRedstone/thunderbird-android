package net.thunderbird.app.ubuntutouch

import com.fsck.k9.backend.api.BackendStorage
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlinx.coroutines.runBlocking
import net.thunderbird.app.ubuntutouch.settings.UtAccountNotificationSettings
import net.thunderbird.app.ubuntutouch.settings.UtGeneralPreferences
import net.thunderbird.app.ubuntutouch.settings.suppressesAt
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

/** One Lomiri notification card, with no sender, subject or preview text by construction. Null [counter]: no emblem. */
internal data class PostalCard(
    val tag: String,
    val summary: String,
    val body: String,
    val counter: Int? = null,
    /** What a tap opens: URLs for the url-dispatcher, the first being the default. Empty: the card does nothing. */
    val actions: List<String> = emptyList(),
)

/** What each account currently has posted, kept across restarts so the launcher emblem total survives them. */
internal interface NotifiedCounts {
    /** Posted count per account id (as text). */
    fun load(): Map<String, Int>
    fun set(account: String, count: Int)
    fun remove(account: String)

    companion object {
        /** A fresh store that forgets on restart; one per notifier, so never shared. */
        fun inMemory(): NotifiedCounts = object : NotifiedCounts {
            private val counts = mutableMapOf<String, Int>()
            override fun load(): Map<String, Int> = counts.toMap()
            override fun set(account: String, count: Int) {
                counts[account] = count
            }

            override fun remove(account: String) {
                counts.remove(account)
            }
        }
    }
}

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
    private val counts: NotifiedCounts = NotifiedCounts.inMemory(),
    private val enabled: (AccountId) -> Boolean = { true },
    private val quietTime: () -> Boolean = { false },
) : NewMailNotifier {
    // What each account currently has posted; the emblem shows the total. Read from the store so a restart keeps it.
    private val pending: MutableMap<String, Int> by lazy {
        storeSafely { counts.load() }?.toMutableMap()
            ?: mutableMapOf()
    }

    override fun newMail(account: AccountId, accountName: String, count: Int) {
        // Per account switch, Thunderbird's "New mail notifications": off posts no card and leaves the emblem alone.
        // Thunderbird's Quiet Time with "Disable notifications" posts nothing inside the window either.
        if (count <= 0 || storeSafely { enabled(account) } == false || storeSafely { quietTime() } == true) return
        val card = when (appearance()) {
            LockscreenNotificationAppearance.None -> return

            LockscreenNotificationAppearance.AppName -> PostalCard(
                tag(account),
                appName,
                "",
                total(account, count),
                inboxTap(account),
            )

            else -> {
                val summary = runBlocking { summary(account, accountName, count) }
                PostalCard(
                    tag(account),
                    summary.title,
                    summary.contentText.orEmpty(),
                    total(account, count),
                    inboxTap(account),
                )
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
        pending.remove(account.toString())
        // Best effort, like posting.
        @Suppress("TooGenericExceptionCaught")
        try {
            storeSafely { counts.remove(account.toString()) }
            postal.clear(listOf(tag(account)))
            postal.setCounter(pending.values.sum())
        } catch (_: Exception) {
            // A broken notification service must never fail opening the inbox.
        }
    }

    @Synchronized
    private fun total(account: AccountId, count: Int): Int {
        pending[account.toString()] = count
        storeSafely { counts.set(account.toString(), count) }
        return pending.values.sum()
    }

    // A broken count store costs the emblem its memory across restarts, never the notification.
    @Suppress("TooGenericExceptionCaught")
    private fun <T> storeSafely(block: () -> T): T? = try {
        block()
    } catch (_: Exception) {
        null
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

    // The sync reports how many messages arrived, not which, so a tap opens the account's inbox.
    private fun inboxTap(account: AccountId) = listOfNotNull(AppLink.Inbox(account).toUrl())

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
 * mail that was already there. The same holds when the server rebuilds a folder under a new UIDVALIDITY: Thunderbird
 * refetches it from scratch and every message looks new, so that sync is treated as a first one.
 */
internal interface FolderBaseline {
    fun isEstablished(folder: String): Boolean

    /**
     * After a sync: whether the folder is still the one the baseline was taken for. False when the server changed
     * its UIDVALIDITY since, in which case the caller treats the sync as a first one and calls [establish].
     */
    fun isCurrent(folder: String): Boolean = true

    fun establish(folder: String)

    companion object {
        val Established = object : FolderBaseline {
            override fun isEstablished(folder: String) = true
            override fun establish(folder: String) = Unit
        }
    }
}

/**
 * The baseline kept as folder extras in the UT message store, next to Thunderbird's own folder state: the UIDVALIDITY
 * the folder had when it was last baselined. A bare baseline from before UIDVALIDITY was recorded adopts the current
 * value without suppressing anything.
 */
internal class StoredFolderBaseline(private val storage: BackendStorage) : FolderBaseline {
    override fun isEstablished(folder: String): Boolean = extra(folder, BASELINE_KEY) != null

    override fun isCurrent(folder: String): Boolean {
        val current = extra(folder, UID_VALIDITY_KEY)
        val recorded = extra(folder, VALIDITY_KEY)
        return when {
            current == null -> true

            // Nothing to compare with: do not suppress.
            recorded == null -> true.also { establish(folder) }

            // Legacy baseline: adopt.
            else -> recorded == current
        }
    }

    override fun establish(folder: String) {
        val backendFolder = storage.getFolder(folder)
        backendFolder.setFolderExtraNumber(BASELINE_KEY, 1)
        extra(folder, UID_VALIDITY_KEY)?.let { backendFolder.setFolderExtraNumber(VALIDITY_KEY, it) }
    }

    private fun extra(folder: String, key: String): Long? = try {
        storage.getFolder(folder).getFolderExtraNumber(key)
    } catch (_: IllegalStateException) {
        null // Folder not stored yet: nothing has synced.
    }

    private companion object {
        const val BASELINE_KEY = "utNewMailBaseline"
        const val VALIDITY_KEY = "utNewMailBaselineValidity"
        const val UID_VALIDITY_KEY = "imapUidValidity"
    }
}

/** Posts through Lomiri's Postal on the phone; the desktop build has nothing to post to. */
@OptIn(ExperimentalTime::class)
internal fun newMailNotifier(
    isUbuntuTouch: Boolean,
    preferences: UtGeneralPreferences,
    accountNotifications: UtAccountNotificationSettings,
    clock: Clock = Clock.System,
): NewMailNotifier =
    if (isUbuntuTouch) {
        PostalNewMailNotifier(
            DbusPostalClient(currentAppId()),
            appearance = { preferences.lockScreenNotificationVisibility.value.toAppearance() },
            counts = accountNotifications,
            enabled = accountNotifications::isEnabled,
            quietTime = { preferences.quietTime.value.suppressesAt(clock) },
        )
    } else {
        NewMailNotifier.None
    }
