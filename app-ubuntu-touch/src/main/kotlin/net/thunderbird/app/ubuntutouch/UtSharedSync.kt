package net.thunderbird.app.ubuntutouch

import app.k9mail.legacy.mailstore.ListenableMessageStore
import app.k9mail.legacy.mailstore.MessageStoreFactory
import app.k9mail.legacy.mailstore.MessageStoreManager
import app.k9mail.legacy.mailstore.MoreMessages
import app.k9mail.legacy.message.controller.MessageReference
import app.k9mail.legacy.message.controller.MessagingListener
import com.fsck.k9.backend.BackendManager
import com.fsck.k9.backend.api.Backend
import com.fsck.k9.backend.api.BackendStorage
import com.fsck.k9.backend.api.SyncConfig
import com.fsck.k9.backend.api.SyncListener
import com.fsck.k9.backend.imap.ImapPushConfigProvider
import com.fsck.k9.backends.DefaultImapBackendFactory
import com.fsck.k9.backends.OAuth2TokenProviderCreator
import com.fsck.k9.backends.toImapServerSettings
import com.fsck.k9.controller.ControllerThreadSetup
import com.fsck.k9.controller.MessagingController
import com.fsck.k9.controller.SyncNotifier
import com.fsck.k9.controller.SyncPolicy
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mail.power.PowerManager
import com.fsck.k9.mail.power.WakeLock
import com.fsck.k9.mail.ssl.PlainSocketFactory
import com.fsck.k9.mail.ssl.TrustedSocketFactory
import com.fsck.k9.mail.store.imap.DefaultImapStoreFactory
import com.fsck.k9.mail.store.imap.IdleRefreshManager
import com.fsck.k9.mail.store.imap.IdleRefreshTimer
import com.fsck.k9.mail.store.imap.ImapStore
import com.fsck.k9.mail.store.imap.OpenMode
import com.fsck.k9.mailstore.SyncLocalFolder
import com.fsck.k9.mailstore.SyncLocalMessage
import com.fsck.k9.mailstore.SyncMessageListCache
import com.fsck.k9.mailstore.SyncMessageListCacheProvider
import com.fsck.k9.notification.NewMailAccountRules
import com.fsck.k9.notification.NewMailCandidate
import com.fsck.k9.notification.NewMailNotificationRules
import com.fsck.k9.notification.NotificationStrategy
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import net.thunderbird.app.ubuntutouch.settings.UtAccountLegacySettings
import net.thunderbird.app.ubuntutouch.settings.UtAccountNotificationSettings
import net.thunderbird.app.ubuntutouch.settings.UtGeneralPreferences
import net.thunderbird.app.ubuntutouch.settings.UtPrivacySettings
import net.thunderbird.backend.api.BackendFactory
import net.thunderbird.backend.api.BackendStorageFactory
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.android.account.DeletePolicy
import net.thunderbird.core.android.account.Expunge
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.core.common.exception.MessagingException
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.core.featureflag.FeatureFlagProvider
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderId
import net.thunderbird.feature.mail.message.MessageId
import net.thunderbird.feature.mail.message.list.LocalDeleteOperationDecider
import net.thunderbird.feature.notification.api.NotificationId
import net.thunderbird.feature.notification.api.NotificationManager
import net.thunderbird.feature.notification.api.command.outcome.NotificationCommandOutcome
import net.thunderbird.feature.notification.api.content.Notification
import org.koin.dsl.module
import org.koin.dsl.onClose

private const val AUTO_DOWNLOAD_BYTES = 1024 * 1024
private const val BARRIER_TIMEOUT_SECONDS = 180L
private const val MAX_SEND_ATTEMPTS = 5
private const val LOCK_WAIT_STEP_MILLIS = 100L
private const val WAKE_LOCK_TIMEOUT_MILLIS = 120_000L

/**
 * What the engine's `oAuthState` holds for an OAuth account that has tokens. Thunderbird's own state is an AppAuth
 * blob that its Android token provider reads; here the tokens stay in the protected store and the engine gets its
 * bearer from [OAuthMailAuthentication], so this is only the "a grant exists" signal behind the controller's
 * pre-flight check. It carries no secret.
 */
internal const val UT_OAUTH_GRANT_STATE = "ut-oauth-grant"

/** [LegacyAccount] view of a [UtMailAccount], extending the store adapters' placeholder with real settings. */
internal fun utLegacyAccount(
    account: UtMailAccount,
    passwords: AccountPasswords?,
    oAuthState: String? = null,
): LegacyAccount =
    folderDefaultsAccount(account.id).copy(
        name = account.displayName,
        email = account.address,
        oAuthState = oAuthState,
        incomingServerSettings = passwords?.let { account.incoming.newPassword(it.incoming) } ?: account.incoming,
        outgoingServerSettings = passwords?.let { account.outgoing.newPassword(it.outgoing) } ?: account.outgoing,
        // Thunderbird files a Sent copy after sending; the Sent folder (or none) is the account's own choice.
        isUploadSentMessages = true,
        // The same sync parameters the UT session uses: manual expunge, remote deletions, 1 MB auto-download.
        expungePolicy = Expunge.EXPUNGE_MANUALLY,
        // Deleting moves to the Trash folder, as in Thunderbird.
        deletePolicy = DeletePolicy.ON_DELETE,
        isSyncRemoteDeletions = true,
        maximumAutoDownloadMessageSize = AUTO_DOWNLOAD_BYTES,
        maximumPolledMessageAge = -1,
        useCompression = false,
    )

/**
 * Serves [UtAccountManager]'s accounts to the shared engine as [LegacyAccount]s. Passwords are read when an operation
 * [begin]s, not on every engine lookup. The engine's own changes stay in memory, except the folder delimiter, which
 * [stored] keeps.
 */
@Suppress("TooManyFunctions") // The full account manager contract; most members are unsupported.
internal class UtLegacyAccounts(
    private val accounts: UtAccountManager,
    private val stored: UtAccountLegacySettings? = null,
    /** The server id of each special folder the account has, as the UT folder roles stand now. */
    private val specialFolders: (UtMailAccount) -> Map<MailFolderRole, String> = { emptyMap() },
    private val folderId: (AccountId, String) -> FolderId? = { _, _ -> null },
    /** The server id of the folder that receives the Sent copy, or null for none. */
    private val sentFolder: (UtMailAccount) -> String? = { null },
) : LegacyAccountManager {
    private val cache = ConcurrentHashMap<AccountId, LegacyAccount>()

    fun begin(id: AccountId) {
        cache.remove(id)
    }

    override fun findById(accountId: AccountId): LegacyAccount? {
        val account = accounts.findById(accountId) ?: return null.also { cache.remove(accountId) }
        return cache.compute(accountId) { _, current ->
            val base = utLegacyAccount(
                account,
                if (account.isOAuth) null else accounts.passwords(accountId),
                oAuthState = if (accounts.hasOAuthGrant(account)) UT_OAUTH_GRANT_STATE else null,
            ).let { stored?.apply(it) ?: it }.withSpecialFolders(account)
            if (current == null) base else carryEngineState(base, current)
        }
    }

    /** The server id of [account]'s folder for [role], as the folder roles stand now. */
    fun serverFolder(account: UtMailAccount, role: MailFolderRole): String? = specialFolders(account)[role]

    /** Where Thunderbird files deletes, archives and spam: the account's folder roles, re-read on every lookup. */
    private fun LegacyAccount.withSpecialFolders(account: UtMailAccount): LegacyAccount {
        val roles = specialFolders(account)
        fun id(role: MailFolderRole) = roles[role]?.let { folderId(account.id, it) }
        return copy(
            trashFolderId = id(MailFolderRole.TRASH),
            archiveFolderId = id(MailFolderRole.ARCHIVE),
            spamFolderId = id(MailFolderRole.SPAM),
            sentFolderId = sentFolder(account)?.let { folderId(account.id, it) },
            draftsFolderId = id(MailFolderRole.DRAFTS),
        )
    }

    private fun carryEngineState(base: LegacyAccount, current: LegacyAccount) = base.copy(
        folderPathDelimiter = current.folderPathDelimiter,
        lastFolderListRefreshTime = current.lastFolderListRefreshTime,
    )

    override fun updateSync(accountId: AccountId, transform: (LegacyAccount) -> LegacyAccount): LegacyAccount? {
        val current = findById(accountId) ?: return null
        val updated = transform(current)
        cache[accountId] = updated
        // Kept, as Android keeps it in the account's settings: the drawer nests folders on it before the next refresh.
        if (updated.folderPathDelimiter != current.folderPathDelimiter) {
            stored?.setFolderPathDelimiter(accountId, updated.folderPathDelimiter)
        }
        return updated
    }

    override suspend fun update(accountId: AccountId, transform: (LegacyAccount) -> LegacyAccount): LegacyAccount? =
        updateSync(accountId, transform)

    override fun findAll(): List<LegacyAccount> = accounts.findAll().mapNotNull { findById(it.id) }
    override fun observeAll(): Flow<List<LegacyAccount>> = flowOf(findAll())
    override fun observeById(accountId: AccountId): Flow<LegacyAccount?> = flowOf(findById(accountId))
    override fun moveAccount(accountId: AccountId, newPosition: Int): Unit = unsupported()
    override suspend fun create(account: LegacyAccount): Unit = unsupported()
    override fun createSync(account: LegacyAccount): Unit = unsupported()

    private fun unsupported(): Nothing =
        throw UnsupportedOperationException("UT accounts are managed by UtAccountManager")
}

/** Foreground only: no wake locks to hold, no push, no alarms. Anything that would need them fails loudly. */
internal object UtSyncPlatform : PowerManager, IdleRefreshManager, ImapPushConfigProvider {
    override fun newWakeLock(tag: String): WakeLock = object : WakeLock {
        override fun acquire(timeout: Long) = Unit
        override fun acquire() = Unit
        override fun setReferenceCounted(counted: Boolean) = Unit
        override fun release() = Unit
    }

    override fun startTimer(timeout: Long, callback: () -> Unit): IdleRefreshTimer =
        error("Background mail is not configured")

    override fun resetTimers(): Unit = error("Background mail is not configured")
    override val maxPushFoldersFlow: Flow<Int> = flowOf(0)
    override val idleRefreshMinutesFlow: Flow<Int> = flowOf(0)
}

/**
 * Collects new-mail counts for the repository to forward to [NewMailNotifier] (the Postal path). Every other
 * notification the engine can raise is dropped, except the account problems, which go to [AccountErrorNotifier].
 */
@Suppress("TooManyFunctions") // One no-op per engine notification.
internal class UtSyncNotifier(private val errors: AccountErrorNotifier = AccountErrorNotifier.None) : SyncNotifier {
    private val counts = ConcurrentHashMap<AccountId, AtomicInteger>()

    /** New messages announced for [account] since the last call. */
    fun drain(account: AccountId): Int = counts.remove(account)?.get() ?: 0

    override fun addNewMailNotification(accountId: AccountId, message: SyncLocalMessage, silent: Boolean) {
        counts.getOrPut(accountId) { AtomicInteger() }.incrementAndGet()
    }

    override fun showCertificateErrorNotification(accountId: AccountId, incoming: Boolean) =
        errors.certificateError(accountId, incoming)

    override fun clearCertificateErrorNotifications(accountId: AccountId, incoming: Boolean) =
        errors.clearCertificateError(accountId, incoming)

    override fun showAuthenticationErrorNotification(accountId: AccountId, incoming: Boolean) =
        errors.authenticationError(accountId, incoming)

    override fun clearAuthenticationErrorNotification(accountId: AccountId, incoming: Boolean) =
        errors.clearAuthenticationError(accountId, incoming)

    override fun showSendingNotification(accountId: AccountId) = Unit
    override fun clearSendingNotification(accountId: AccountId) = Unit
    override fun showSendFailedNotification(accountId: AccountId, exception: Exception) =
        errors.sendFailed(accountId)

    override fun clearSendFailedNotification(accountId: AccountId) = errors.clearSendFailed(accountId)

    override fun showFetchingMailNotification(accountId: AccountId, folder: SyncLocalFolder) = Unit
    override fun showEmptyFetchingMailNotification(accountId: AccountId) = Unit
    override fun clearFetchingMailNotification(accountId: AccountId) = Unit
    override fun restoreNewMailNotifications(accounts: List<AccountId>) = Unit
    override fun removeNewMailNotification(accountId: AccountId, messageReference: MessageReference) = Unit
    override fun clearNewMailNotifications(
        accountId: AccountId,
        selector: (List<MessageReference>) -> List<MessageReference>,
    ) = Unit

    override fun clearNewMailNotifications(accountId: AccountId, clearNewMessageState: Boolean) = Unit
}

/**
 * What the account settings say about new mail, as Thunderbird's own [NewMailNotificationRules] input.
 * Contacts only and chat filtering are off: Ubuntu Touch has no address book source and no chat headers to read.
 */
internal fun interface UtNotifyAccountRules {
    fun rules(account: AccountId): NewMailAccountRules

    companion object {
        val Defaults = UtNotifyAccountRules {
            NewMailAccountRules(
                isNotifyNewMail = true,
                isNotifySelfNewMail = true,
                isNotifyContactsMailOnly = false,
                isIgnoreChatMessages = false,
            )
        }
    }
}

/**
 * Like the UT session, only new mail in the Inbox is announced; whether it is announced at all is Thunderbird's
 * [NewMailNotificationRules] over the account's notification settings (New mail notifications, Include outgoing mail).
 * [ownAddresses] are the account's own addresses, in lower case.
 */
internal class UtNotificationStrategy(
    private val stores: UtMessageStoreProvider,
    private val accountRules: UtNotifyAccountRules = UtNotifyAccountRules.Defaults,
    private val ownAddresses: (AccountId) -> Set<String> = { emptySet() },
    logger: Logger = silentEngineLogger,
) : NotificationStrategy {
    private val rules = NewMailNotificationRules(logger)

    override fun shouldNotifyForMessage(
        accountId: AccountId,
        localFolder: SyncLocalFolder,
        message: SyncLocalMessage,
        isOldMessage: Boolean,
    ): Boolean {
        if (stores.get(accountId).getFolder(localFolder.serverId) { it.type } != FolderType.INBOX) return false
        val own = ownAddresses(accountId)
        return rules.shouldNotify(
            accountRules.rules(accountId),
            NewMailCandidate(
                isFolderVisible = true,
                isFolderNotificationsEnabled = true,
                isOld = isOldMessage,
                isSeen = message.isSet(Flag.SEEN),
                isChatMessage = false,
                isFromOwnIdentity = message.from.orEmpty().any { it.address.lowercase() in own },
                isFromKnownContact = { true },
            ),
        )
    }
}

private object NoMessageListCache : SyncMessageListCache {
    override fun setFlagForMessages(messageIds: List<MessageId>, flag: Flag, value: Boolean) = Unit
    override fun setValueForThreads(threadRootIds: List<Long>, flag: Flag, value: Boolean) = Unit
    override fun removeFlagForMessages(messageIds: List<MessageId>, flag: Flag) = Unit
    override fun removeFlagForThreads(threadRootIds: List<Long>, flag: Flag) = Unit
    override fun hideMessages(messages: List<SyncLocalMessage>) = Unit
    override fun unhideMessages(messages: List<SyncLocalMessage>) = Unit
    override fun isMessageHidden(messageId: MessageId, folderId: FolderId): Boolean = false
}

private object QuietNotificationManager : NotificationManager {
    override fun send(notification: Notification): Flow<NotificationCommandOutcome<Notification>> = emptyFlow()
    override fun dismiss(id: NotificationId): Flow<NotificationCommandOutcome<Notification>> = emptyFlow()
    override fun dismiss(notification: Notification): Flow<NotificationCommandOutcome<Notification>> = emptyFlow()
}

private object NoLocalDeletes : LocalDeleteOperationDecider {
    override fun isDeleteImmediately(accountId: AccountId, folderId: FolderId): Boolean = false
}

private object UtSyncPolicy : SyncPolicy {
    override val maxSendAttempts: Int = MAX_SEND_ATTEMPTS
    override val manualWakeLockTimeoutMillis: Long = WAKE_LOCK_TIMEOUT_MILLIS
    override val identityHeader: String = "X-K9mail-Identity"
    override val isDebug: Boolean = false
}

/** The connections and credentials one engine operation owns; closed when it ends, is cancelled or is retired. */
internal class ActiveOperation(val sockets: CancellableSocketFactory, val resources: MailSessionResources) {
    /** The connection used only to read a mailbox's live UIDVALIDITY before a change is sent; opened on first use. */
    @Volatile var validityStore: ImapStore? = null

    /** The exception the engine's backend reported with the last failed folder sync, if it reported one. */
    @Volatile var syncFailure: Exception? = null
}

/**
 * The engine's own backend with one addition: the exception a failed folder sync reports. The controller passes its
 * listeners only the message, so without this the real error (a rejected password, an untrusted certificate, a
 * dropped connection, a server's NO) is lost before the UT repositories see it. The sync listener is still called
 * as before, so the controller's authentication and certificate handling is unchanged.
 */
private class FailureReportingBackend(
    private val delegate: Backend,
    private val connections: UtEngineConnections,
    private val id: AccountId,
) : Backend by delegate {
    override fun sync(folderServerId: String, syncConfig: SyncConfig, listener: SyncListener) {
        delegate.sync(
            folderServerId,
            syncConfig,
            object : SyncListener by listener {
                override fun syncFailed(folderServerId: String, message: String, exception: Exception?) {
                    connections.active[id]?.syncFailure = exception
                    listener.syncFailed(folderServerId, message, exception)
                }
            },
        )
    }
}

/**
 * Sockets for a backend the controller may build and use at any time. Over an operation they are that operation's
 * (cancellable, closed with it). With none running there is no connection to give: the failure is an ordinary
 * connection error, so a queued command stays queued and goes out with the next operation.
 */
internal class OperationSockets(
    private val connections: UtEngineConnections,
    private val id: AccountId,
) : TrustedSocketFactory, PlainSocketFactory {
    private fun active() = connections.active[id]?.sockets ?: throw java.io.IOException("No mail operation in progress")

    // STARTTLS connects in the clear first; that socket must be the operation's too, or closing it cannot interrupt a
    // server that never answers.
    override fun createPlainSocket(): java.net.Socket = active().createPlainSocket()

    override fun createSocket(socket: java.net.Socket?, host: String, port: Int, clientCertificateAlias: String?) =
        active().createSocket(socket, host, port, clientCertificateAlias)
}

/**
 * The engine's own backend with one addition: before a command changes server messages by id, the folder's live
 * UIDVALIDITY must still be the one its cache was synced against, as the UT session required. A changed mailbox
 * makes the ids meaningless, so that command is dropped (permanent failure) and the next sync rebuilds the folder.
 * Emptying a folder also expunges it: UT never leaves deleted-flagged mail behind after "Empty".
 */
private class ValidatingBackend(
    private val delegate: Backend,
    private val validity: (folder: String) -> Pair<Long?, Long>,
) : Backend by delegate {
    private fun check(folder: String) {
        val (stored, live) = validity(folder)
        if (stored == null || stored != live) {
            throw MessagingException("Mailbox identity changed; queued change dropped", true)
        }
    }

    override fun setFlag(folderServerId: String, messageServerIds: List<String>, flag: Flag, newState: Boolean) {
        check(folderServerId)
        delegate.setFlag(folderServerId, messageServerIds, flag, newState)
    }

    override fun markAllAsRead(folderServerId: String) {
        check(folderServerId)
        delegate.markAllAsRead(folderServerId)
    }

    override fun expunge(folderServerId: String) {
        check(folderServerId)
        delegate.expunge(folderServerId)
    }

    override fun deleteMessages(folderServerId: String, messageServerIds: List<String>) {
        check(folderServerId)
        delegate.deleteMessages(folderServerId, messageServerIds)
    }

    override fun deleteAllMessages(folderServerId: String) {
        check(folderServerId)
        delegate.deleteAllMessages(folderServerId)
        delegate.expunge(folderServerId)
    }

    override fun moveMessages(
        sourceFolderServerId: String,
        targetFolderServerId: String,
        messageServerIds: List<String>,
    ): Map<String, String>? {
        check(sourceFolderServerId)
        return delegate.moveMessages(sourceFolderServerId, targetFolderServerId, messageServerIds)
    }

    override fun moveMessagesAndMarkAsRead(
        sourceFolderServerId: String,
        targetFolderServerId: String,
        messageServerIds: List<String>,
    ): Map<String, String>? {
        check(sourceFolderServerId)
        return delegate.moveMessagesAndMarkAsRead(sourceFolderServerId, targetFolderServerId, messageServerIds)
    }

    override fun copyMessages(
        sourceFolderServerId: String,
        targetFolderServerId: String,
        messageServerIds: List<String>,
    ): Map<String, String>? {
        check(sourceFolderServerId)
        return delegate.copyMessages(sourceFolderServerId, targetFolderServerId, messageServerIds)
    }
}

/**
 * The operations running on the engine, one per account at a time. The engine builds its backend lazily and from
 * another thread, so it finds the running operation's sockets here instead of holding sockets of its own.
 */
internal class UtEngineConnections(val sockets: TrustedSocketFactory) {
    val active = ConcurrentHashMap<AccountId, ActiveOperation>()
    private val locks = ConcurrentHashMap<AccountId, ReentrantLock>()

    fun lock(id: AccountId): ReentrantLock = locks.getOrPut(id) { ReentrantLock() }

    fun current(id: AccountId): ActiveOperation = checkNotNull(active[id]) { "No mail operation in progress" }
}

/**
 * Thunderbird's [MessagingController] driving the UT account stores: folder lists, mailbox sync, flags, moves, copies,
 * search on the server, drafts and the Outbox. The controller's own pending commands are the record of intent; rows
 * the older UT queues left behind are handed over once by [LegacyWriteMigration]. It is never asked to `checkMail`
 * on its own (that sends the Outbox); the UT repositories decide when to send.
 *
 * Work happens inside an [Operation] from [begin]: it owns the operation's sockets, is cancelled with the caller's
 * [MailOperation], and is retired by [UtAccountManager] when the account is removed or its credentials change.
 */
// One engine facade: each controller operation the UT repositories use.
@Suppress("LongParameterList", "TooManyFunctions")
internal class UtSharedSync(
    private val controller: MessagingController,
    private val accounts: UtLegacyAccounts,
    private val ut: UtAccountManager,
    private val stores: UtMessageStoreProvider,
    private val localStores: UtSyncLocalStoreProvider,
    private val notifier: UtSyncNotifier,
    private val newMail: NewMailNotifier,
    private val backends: BackendManager,
    private val connections: UtEngineConnections,
    val outbox: UtOutbox,
    private val diagnostics: SyncDiagnosticLog = SyncDiagnosticLog.None,
) : AutoCloseable {
    private val failures = ConcurrentHashMap<AccountId, String>()
    private val listener = messagingListener("UtSharedSync listener") { method, args ->
        if (method == "synchronizeMailboxFailed") failures[args[0] as AccountId] = args[2] as? String ?: "failed"
    }

    init {
        controller.listeners.add(listener)
    }

    /** The account as Thunderbird's code sees it, with its stored settings. Blocking; IO callers only. */
    fun legacyAccount(id: AccountId): LegacyAccount? = accounts.findById(id)

    /**
     * Start of one repository operation: re-reads the account's credentials and opens fresh connections owned by
     * [operation]. Waits for any other operation on the same account. Close the result when done.
     */
    fun begin(id: AccountId, operation: MailOperation = MailOperation()): Operation {
        val startedAt = System.currentTimeMillis()
        val lock = connections.lock(id)
        // A wait behind another operation, such as an automatic check, can still be cancelled.
        while (!lock.tryLock(LOCK_WAIT_STEP_MILLIS, TimeUnit.MILLISECONDS)) operation.ensureActive()
        val sockets = CancellableSocketFactory(connections.sockets)
        val resources = MailSessionResources(sockets)
        try {
            operation.register(resources)
            operation.ensureActive()
            val account = checkNotNull(ut.findById(id)) { "Account not found" }
            ut.registerSession(account, resources)
            resources.own(AutoCloseable { ut.releaseSession(resources) })
            accounts.begin(id)
            // Each operation gets a backend built over its own sockets; a cached one would hold the previous ones.
            backends.removeBackend(id)
            val active = ActiveOperation(sockets, resources)
            connections.active[id] = active
            return Operation(id, account, active, operation, lock)
        } catch (@Suppress("TooGenericExceptionCaught") failure: Throwable) {
            diagnostics.stepFailed("begin", startedAt, failure)
            try {
                resources.close()
            } finally {
                operation.release(resources)
                lock.unlock()
            }
            throw failure
        }
    }

    inner class Operation internal constructor(
        private val id: AccountId,
        private val account: UtMailAccount,
        private val active: ActiveOperation,
        private val operation: MailOperation,
        private val lock: ReentrantLock,
    ) : AutoCloseable {
        fun ensureActive() {
            active.resources.ensureActive()
            operation.ensureActive()
        }

        fun refreshFolders() = recorded("folders", folder = null) {
            ensureActive()
            var failure: Exception? = null
            controller.refreshFolderListSynchronous(id) { failure = it }
            // A cancelled or retired operation reports that, not the connection error its closed sockets caused.
            ensureActive()
            failure?.let { throw it }
        }

        /** Runs [step], recording its start, end or failure class and the folder's local message count. */
        private fun <T> recorded(step: String, folder: String?, run: () -> T): T {
            val startedAt = System.currentTimeMillis()
            diagnostics.stepStarted(step, folder, folder?.let(::localCount))
            val result = try {
                run()
            } catch (@Suppress("TooGenericExceptionCaught") failure: Throwable) {
                diagnostics.stepFailed(step, startedAt, failure, folder, folder?.let(::localCount))
                throw failure
            }
            diagnostics.stepFinished(step, startedAt, folder, folder?.let(::localCount))
            return result
        }

        private fun localCount(folder: String): Int? =
            runCatching { stores.backendStorage(id).getFolder(folder).getMessageServerIds().size }.getOrNull()

        fun sync(folder: String) = recorded("sync", folder) {
            syncFolder(folder) { controller.synchronizeMailboxBlocking(id, folder) }
        }

        /**
         * Thunderbird's "Load more messages": [MessagingController.loadMoreMessagesSynchronous] raises the folder's
         * visible limit by the account's display count and syncs the folder again over this operation's connections.
         */
        fun loadMore(folder: String) = recorded("load-more", folder) { loadMoreNow(folder) }

        private fun loadMoreNow(folder: String) = syncFolder(folder) {
            val folderId = checkNotNull(stores.get(id).getFolderId(folder)) { "Folder absent from cache" }
            // ImapSync only recomputes moreMessages while it is UNKNOWN, so without this the footer would stay on
            // after the last page has been loaded.
            stores.get(id).setMoreMessages(folderId, MoreMessages.UNKNOWN)
            controller.loadMoreMessagesSynchronous(id, folderId)
        }

        private fun syncFolder(folder: String, run: () -> Unit) {
            ensureActive()
            failures.remove(id)
            active.syncFailure = null
            notifier.drain(id)
            // Like the UT session: a folder's first completed sync only learns what is already there.
            val baseline = StoredFolderBaseline(stores.backendStorage(id))
            val established = baseline.isEstablished(folder)
            run()
            ensureActive()
            val reported = failures.remove(id)
            val engineFailure = active.syncFailure.also { active.syncFailure = null }
            // The engine's own exception when it gave one (the password prompt and the log read its type); only a
            // failure reported by message alone, such as a queued command that was refused, has nothing else.
            if (engineFailure != null) throw engineFailure
            reported?.let { error(it) }
            // Serialised with account removal: nothing is written back for an account removed mid-sync.
            ut.withCurrentAccount(account) {
                ensureActive()
                stores.backendStorage(id).getFolder(folder)
                    .setFolderExtraString(CACHE_BINDING_KEY, mailCacheBinding(account))
                if (!established) baseline.establish(folder)
            }
            val arrived = notifier.drain(id)
            if (established && arrived > 0) newMail.newMail(id, account.displayName, arrived)
        }

        /**
         * Sends what the engine has queued for the account (its own pending commands, in order) over this
         * operation's connections. Returns whether the queue is now empty; a command the server did not accept
         * stays queued, as Thunderbird's does, and holds back the ones after it.
         */
        fun flush(): Boolean {
            ensureActive()
            try {
                controller.processPendingCommandsSynchronous(id)
            } catch (@Suppress("SwallowedException") failure: MessagingException) {
                // A cancelled or retired operation reports that, not the connection error its closed sockets caused.
                ensureActive()
                return false
            }
            ensureActive()
            return localStores.getInstance(id).pendingCommands.isEmpty()
        }

        /**
         * Sends what is waiting in Thunderbird's Outbox through the controller, over this operation's connections,
         * then uploads the Sent copy the controller queued (none when the account keeps no Sent copy). An attempt that
         * fails or is interrupted leaves its message in the Outbox as an error; it is never sent again until the user
         * releases it.
         */
        fun sendOutbox(): OutboxRun {
            ensureActive()
            outbox.prepare(id)
            try {
                controller.sendPendingMessagesSynchronous(id)
            } finally {
                outbox.settle(id)
            }
            ensureActive()
            awaitLocalWork()
            val copied = flush()
            return OutboxRun(unsent = outbox.waiting(id).size, copyPending = !copied)
        }

        /**
         * Thunderbird's saveDraft over this operation's connections: stores [message] in the account's Drafts folder
         * (replacing [existing] when given) and uploads it at once. Returns the stored id, or null on failure.
         */
        fun saveDraft(message: com.fsck.k9.mail.Message, existing: Long?): Long? {
            ensureActive()
            // Offline, the earlier save is still only queued: the controller replaces it locally and the queued
            // replace later uploads the new copy only, so a failed settle is not a failed save.
            if (existing != null) runCatching { settleDrafts() }.onFailure { ensureActive() }
            val saved = controller.saveDraft(
                id,
                message,
                existing?.let {
                    id.messageIdOf(it)
                },
                message.subject,
            )?.legacy()
            awaitLocalWork()
            flush()
            return saved
        }

        // Changing a message by id needs the folder's UIDVALIDITY on record (see ValidatingBackend), and a Drafts
        // folder that only ever had uploads has none yet: sync it once, which is cheap for a Drafts folder.
        private fun settleDrafts() {
            val folder = accounts.serverFolder(account, MailFolderRole.DRAFTS) ?: return
            if (StoreMailReads(stores).uidValidity(id, folder) == null) sync(folder)
        }

        /** Thunderbird's deleteDraft for a message [saveDraft] stored; a draft is removed, not moved to Trash. */
        fun deleteDraft(messageId: Long) {
            ensureActive()
            settleDrafts()
            controller.deleteDraftSkippingTrashFolder(id, id.messageIdOf(messageId))
            awaitLocalWork()
            flush()
        }

        /** Downloads the whole message through the engine, like opening it in Thunderbird; throws if it fails. */
        fun downloadMessage(folder: String, uid: String) {
            ensureActive()
            val folderId = checkNotNull(stores.get(id).getFolderId(folder)) { "Folder absent from cache" }
            val done = CountDownLatch(1)
            var failure: Exception? = null
            val listener = messagingListener("UtSharedSync download") { method, args ->
                when (method) {
                    "loadMessageRemoteFinished" -> done.countDown()

                    "loadMessageRemoteFailed" -> {
                        failure = args[3] as? Exception ?: IllegalStateException("Download failed")
                        done.countDown()
                    }
                }
            }
            controller.loadMessageRemote(id, folderId, uid, listener)
            while (!done.await(1, TimeUnit.SECONDS)) ensureActive()
            ensureActive()
            failure?.let { throw it }
        }

        /**
         * Thunderbird's "Search on server": the engine's own searchRemoteMessages asks the server (IMAP SEARCH, which
         * leaves every flag and folder as it is), stores the matches it did not hold as messages of [folder] and
         * fetches their structure. Throws the engine's failure text; the matches are then read from the store.
         */
        fun searchRemote(folder: String, query: String) {
            ensureActive()
            val folderId = checkNotNull(stores.get(id).getFolderId(folder)) { "Folder absent from cache" }
            var failure: String? = null
            var failed = false
            val listener = messagingListener("UtSharedSync remote search") { method, args ->
                if (method == "remoteSearchFailed") {
                    failed = true
                    failure = args.getOrNull(1) as? String
                }
            }
            controller.searchRemoteMessagesSynchronous(id, folderId, query, null, null, listener)
            // A cancelled or retired operation reports that, not the connection error its closed sockets caused.
            ensureActive()
            if (failed) throw RemoteSearchFailedException(failure)
        }

        override fun close() {
            connections.active.remove(id, active)
            backends.removeBackend(id)
            try {
                active.resources.close()
            } finally {
                operation.release(active.resources)
                lock.unlock()
            }
        }
    }

    // The writes. Each applies to the local store at once (the UI reads it) and queues Thunderbird's own pending
    // command, which the controller sends in order whenever an operation has connections; with none running the
    // command simply stays queued (it is persisted in the account store, so it survives a restart).

    /** Whether [id] has a Drafts folder to save into, as the folder roles stand now. */
    fun hasDraftsFolder(id: AccountId): Boolean = accounts.findById(id)?.draftsFolderId != null

    /** The engine's queued commands for [id], none of which has reached the server yet. */
    fun pendingCount(id: AccountId): Int = localStores.getInstance(id).pendingCommands.size

    /** Forgets the queued flag changes; the next sync of each folder restores the server's flags. */
    fun discardFlagCommands(id: AccountId) = (localStores.getInstance(id) as UtSyncLocalStore).removeFlagCommands()

    fun setFlags(id: AccountId, folder: String, uids: List<String>, flag: Flag, value: Boolean) {
        val folderId = folderId(id, folder)
        val local = localStores.getInstance(id).getFolder(folderId)
        local.open()
        val messages = local.getMessagesByUids(uids)
        check(messages.size == uids.distinct().size) { "Message absent from cache" }
        controller.setFlag(id, folderId, messages, flag, value)
    }

    /** Marks every unread message of [folder] read; returns how many were unread. */
    fun markFolderRead(id: AccountId, folder: String): Int {
        val folderId = folderId(id, folder)
        val local = localStores.getInstance(id).getFolder(folderId)
        local.open()
        val unread = local.getMessages().count { !it.isSet(Flag.SEEN) }
        local.setFlags(setOf(Flag.SEEN), true)
        controller.markAllMessagesRead(id, folderId)
        return unread
    }

    /**
     * Files [uids] of [folder]: Thunderbird's delete (into the account's Trash), archive (into its Archive folder) or
     * a plain move to [target] (Spam and Move). The targets of Delete and Archive are the account's special folders
     * as [UtLegacyAccounts] gives them, so [target] must be that folder.
     */
    fun refile(id: AccountId, folder: String, uids: List<String>, kind: RefileKind, target: String) {
        val folderId = folderId(id, folder)
        val targetId = folderId(id, target)
        val references = cachedReferences(id, folderId, targetId, uids)
        val account = checkNotNull(accounts.findById(id)) { "Account not found" }
        when (kind) {
            RefileKind.DELETE -> {
                check(account.trashFolderId == targetId) { "Trash folder changed" }
                controller.deleteMessages(references)
            }

            RefileKind.ARCHIVE -> {
                check(account.archiveFolderId == targetId) { "Archive folder changed" }
                controller.archiveMessages(references)
            }

            RefileKind.SPAM, RefileKind.MOVE -> controller.moveMessages(id, folderId, references, targetId)
        }
        awaitLocalWork()
    }

    /**
     * Copies [uids] of [folder] into [target] with Thunderbird's own copy: the copies appear in the cache at once and
     * the server is told by a pending command, like [refile]. The originals stay where they are.
     */
    fun copy(id: AccountId, folder: String, uids: List<String>, target: String) {
        val folderId = folderId(id, folder)
        val targetId = folderId(id, target)
        controller.copyMessages(id, folderId, cachedReferences(id, folderId, targetId, uids), targetId)
        awaitLocalWork()
    }

    /**
     * Sends what is queued for [id] now (when there is a connection), then reads [folders] back. False when
     * something stays queued for the next sync.
     */
    fun sendQueued(id: AccountId, folders: List<String>, operation: MailOperation): Boolean =
        begin(id, operation).use { engineOperation ->
            val flushed = engineOperation.flush()
            for (folder in folders) {
                engineOperation.ensureActive()
                if (stores.get(id).getFolderId(folder) != null) engineOperation.sync(folder)
            }
            flushed
        }

    private fun cachedReferences(
        id: AccountId,
        folderId: FolderId,
        targetId: FolderId,
        uids: List<String>,
    ): List<MessageReference> {
        check(folderId != targetId) { "Source and destination are the same folder" }
        val local = localStores.getInstance(id).getFolder(folderId)
        local.open()
        check(local.getMessagesByUids(uids).size == uids.distinct().size) { "Message absent from cache" }
        return uids.map { MessageReference(id, folderId, it) }
    }

    /**
     * Empties the account's Trash or Spam folder. The folder must have been synced (its UIDVALIDITY is known); the
     * server is only emptied while that mailbox is still the generation the cache was read from, and is expunged.
     */
    fun emptyFolder(id: AccountId, folder: String, role: MailFolderRole) {
        val folderId = folderId(id, folder)
        val account = checkNotNull(accounts.findById(id)) { "Account not found" }
        check(StoreMailReads(stores).uidValidity(id, folder) != null) { "Sync this folder first" }
        when (role) {
            MailFolderRole.TRASH -> {
                check(account.trashFolderId == folderId) { "Trash folder changed" }
                controller.emptyTrash(id, null)
            }

            MailFolderRole.SPAM -> {
                check(account.spamFolderId == folderId) { "Spam folder changed" }
                controller.emptySpam(id, null)
            }

            else -> error("Only Trash and Spam can be emptied")
        }
        awaitLocalWork()
    }

    private fun folderId(id: AccountId, folder: String): FolderId =
        checkNotNull(stores.get(id).getFolderId(folder)) { "Folder absent from cache" }

    /**
     * Returns once the controller thread has run what was queued before this call: local changes are in the store.
     * A move or copy queues its own "processPendingCommands" job as it runs, so the barrier is queued twice: the
     * second passes only after that job has finished. Otherwise it could run beside the caller's flush and send a
     * copy to the server twice.
     */
    private fun awaitLocalWork() {
        repeat(2) {
            val done = CountDownLatch(1)
            controller.putBackground("barrier", null) { done.countDown() }
            check(done.await(BARRIER_TIMEOUT_SECONDS, TimeUnit.SECONDS)) { "The mail engine did not respond" }
        }
    }

    override fun close() {
        controller.listeners.remove(listener)
        connections.active.values.toList().forEach { runCatching { it.resources.close() } }
        controller.stop()
    }
}

/** What one [UtSharedSync.Operation.sendOutbox] left behind: messages not attempted and a Sent copy still to upload. */
internal data class OutboxRun(val unsent: Int, val copyPending: Boolean)

/** Builds the shared engine over the UT stores. Only called when the switch is on. */
@Suppress("LongParameterList", "LongMethod") // One place that wires the engine to the UT stores.
internal fun buildUtSharedSync(
    ut: UtAccountManager,
    stores: UtMessageStoreProvider,
    database: MailDatabase,
    sockets: TrustedSocketFactory,
    oauth: OAuthMailAuthentication?,
    logger: Logger,
    featureFlags: FeatureFlagProvider,
    newMail: NewMailNotifier,
    errors: AccountErrorNotifier = AccountErrorNotifier.None,
    stored: UtAccountLegacySettings? = null,
    notifications: UtAccountNotificationSettings? = null,
    identities: UtIdentityStore? = null,
    privacy: () -> UtPrivacySettings = { UtPrivacySettings() },
    diagnostics: SyncDiagnosticLog = SyncDiagnosticLog.None,
): UtSharedSync {
    // The sync commands module reads this process-wide hook when it builds pending commands.
    val uidPrefix = UtLocalMessageUidPrefixProvider()
    com.fsck.k9.controller.localMessageUidPrefixProvider = { uidPrefix.get() }
    val roles = MailFolderRoleStore(database, stores)
    val sentCopies = SentCopyStore(database, stores)
    val ledger = SendLedger()
    val accounts = UtLegacyAccounts(
        ut,
        stored,
        specialFolders = { roles.read(it) },
        folderId = { account, server -> stores.get(account).getFolderId(server) },
        sentFolder = { sentCopies.target(it.id) },
    )
    val connections = UtEngineConnections(sockets)
    val tokens = OAuth2TokenProviderCreator { id ->
        val account = checkNotNull(ut.findById(id)) { "Account not found" }
        // Owned by the running operation, so it is released with it.
        connections.current(id).resources.own(
            checkNotNull(oauth) { "OAuth authentication unavailable" }.tokenProvider(account),
        )
    }

    // Opened only to read a live UIDVALIDITY, over the running operation's own sockets.
    fun validityStore(id: AccountId, active: ActiveOperation): ImapStore {
        val settings = checkNotNull(accounts.findById(id)) { "Account not found" }.toImapServerSettings()
        val provider = if (settings.authenticationType == AuthType.XOAUTH2) tokens.create(id) else null
        return DefaultImapStoreFactory().create(settings, PreviewImapConfig, active.sockets, provider, logger)
    }
    val storage = object : BackendStorageFactory {
        override fun createBackendStorage(accountId: AccountId): BackendStorage {
            val account = checkNotNull(ut.findById(accountId)) { "Account not found" }
            return OriginRecordingBackendStorage(
                stores.backendStorage(accountId),
                MessageOriginStore(database),
                accountId,
                mailCacheBinding(account),
            )
        }
    }

    // The folder's cached UIDVALIDITY and the server's now. Needs a running operation: without one the command waits.
    fun liveValidity(id: AccountId, folder: String): Pair<Long?, Long> {
        val active = connections.active[id] ?: throw MessagingException("No mail operation in progress")
        val remote = synchronized(active) {
            (active.validityStore ?: validityStore(id, active).also { active.validityStore = it }).getFolder(folder)
        }
        try {
            remote.open(OpenMode.READ_ONLY)
            active.resources.ensureActive()
            return StoreMailReads(stores).uidValidity(id, folder) to (remote.getUidValidity() ?: -1L)
        } finally {
            remote.close()
        }
    }
    // Over the sockets of the operation running on the account; with none running its connections fail.
    val imap = object : BackendFactory {
        override fun createBackend(accountId: AccountId): Backend {
            val backend = DefaultImapBackendFactory(
                accountManager = accounts,
                powerManager = UtSyncPlatform,
                idleRefreshManager = UtSyncPlatform,
                backendStorageFactory = storage,
                trustedSocketFactory = OperationSockets(connections, accountId),
                oAuth2TokenProviderCreator = tokens,
                clientInfoAppName = "Mail preview",
                clientInfoAppVersion = "0.1",
                logger = logger,
                imapStoreFactory = DefaultImapStoreFactory(),
            ).createBackend(accountId)
            return FailureReportingBackend(
                RecordingSendBackend(
                    accountId,
                    ValidatingBackend(backend) { folder -> liveValidity(accountId, folder) },
                    ledger,
                ),
                connections,
                accountId,
            )
        }
    }
    val backends = BackendManager(mapOf("imap" to imap), accounts)
    val localStores = UtSyncLocalStoreProvider(stores, uidPrefix.get())
    val outboxFolders = UtOutboxFolders(stores)
    val saveData = utSaveMessageDataCreator()
    val notifier = UtSyncNotifier(errors)
    val controller = MessagingController(
        notifier,
        UtNotificationStrategy(
            stores,
            accountRules = notifications?.let { settings ->
                UtNotifyAccountRules { id ->
                    UtNotifyAccountRules.Defaults.rules(id).copy(
                        isNotifyNewMail = settings.isEnabled(id),
                        isNotifySelfNewMail = settings.notifiesForOwnMessages(id),
                    )
                }
            } ?: UtNotifyAccountRules.Defaults,
            ownAddresses = { id ->
                val account = ut.findById(id)
                val stored = account?.let { identities?.list(it) }.orEmpty().mapNotNull { it.identity.email }
                (listOfNotNull(account?.address) + stored).map { it.lowercase() }.toSet()
            },
            logger = logger,
        ),
        localStores,
        SyncMessageListCacheProvider { NoMessageListCache },
        backends,
        MessageStoreManager(
            object : MessageStoreFactory {
                override fun create(accountId: AccountId): ListenableMessageStore =
                    ListenableMessageStore(stores.get(accountId), Dispatchers.Unconfined)
            },
        ),
        saveData,
        NoLocalDeletes,
        uidPrefix,
        emptyList(),
        featureFlags,
        logger,
        logger,
        QuietNotificationManager,
        outboxFolders,
        accounts,
        UtSyncPolicy,
        UtSyncPlatform,
        ControllerThreadSetup { },
    )
    val outbox = UtOutbox(
        stores,
        outboxFolders,
        { account -> UtOutboxStateRepository(stores.database(account), account) },
        saveData,
        ledger,
        OutgoingMailStore(database, privacy),
    )
    return UtSharedSync(
        controller, accounts, ut, stores, localStores, notifier, newMail, backends, connections, outbox, diagnostics,
    )
}

/** The diagnostic log beside the mail database; see [SyncDiagnosticLog]. */
private const val SYNC_DIAGNOSTICS_FILE = "sync-diagnostics.log"

/** The engine and the Outbox, built once for the app. */
internal fun utSharedSyncDiModule() = module {
    // One writer for the file: the engine and the window lifecycle (see [LifecycleDiagnostics]) both record to it.
    single { SyncDiagnosticLog(mailDatabasePath().resolveSibling(SYNC_DIAGNOSTICS_FILE)) }
    single {
        buildUtSharedSync(
            ut = get(),
            stores = get(),
            database = get(),
            sockets = JvmTrustedSocketFactory(),
            oauth = get<OAuthMailAuthentication>(),
            logger = engineLogger(get()),
            featureFlags = get(),
            newMail = get(),
            errors = get(),
            stored = get(),
            notifications = get(),
            identities = get(),
            privacy = { getOrNull<UtGeneralPreferences>()?.privacy?.value ?: UtPrivacySettings() },
            diagnostics = get<SyncDiagnosticLog>().apply {
                StartupTrace.mark("engine-built")
                engineStarted(UtAboutInfo.load().version)
            },
        )
    } onClose { it?.close() }
}

/** The engine's remote search failed; [reason] is its message, which may name the server, so it is never shown. */
internal class RemoteSearchFailedException(reason: String?) : java.io.IOException(reason ?: "Remote search failed")

/** A [MessagingListener] that reports each callback's name and arguments to [handle] and ignores the rest. */
private fun messagingListener(description: String, handle: (method: String, args: Array<Any?>) -> Unit) =
    Proxy.newProxyInstance(
        MessagingListener::class.java.classLoader,
        arrayOf(MessagingListener::class.java),
    ) { proxy, method, args ->
        when (method.name) {
            "equals" -> proxy === args[0]

            "hashCode" -> System.identityHashCode(proxy)

            "toString" -> description

            else -> {
                handle(method.name, args ?: emptyArray())
                null
            }
        }
    } as MessagingListener
