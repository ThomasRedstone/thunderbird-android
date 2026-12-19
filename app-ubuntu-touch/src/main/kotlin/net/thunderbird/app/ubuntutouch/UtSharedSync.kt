package net.thunderbird.app.ubuntutouch

import app.k9mail.legacy.mailstore.ListenableMessageStore
import app.k9mail.legacy.mailstore.MessageStoreFactory
import app.k9mail.legacy.mailstore.MessageStoreManager
import app.k9mail.legacy.message.controller.MessageReference
import app.k9mail.legacy.message.controller.MessagingListener
import com.fsck.k9.backend.BackendManager
import com.fsck.k9.backend.api.Backend
import com.fsck.k9.backend.api.BackendStorage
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
import net.thunderbird.backend.api.BackendFactory
import net.thunderbird.backend.api.BackendStorageFactory
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.android.account.Expunge
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.core.common.exception.MessagingException
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.core.featureflag.FeatureFlagProvider
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.api.OutboxFolderManager
import net.thunderbird.feature.mail.message.list.LocalDeleteOperationDecider
import net.thunderbird.feature.notification.api.NotificationId
import net.thunderbird.feature.notification.api.NotificationManager
import net.thunderbird.feature.notification.api.command.outcome.NotificationCommandOutcome
import net.thunderbird.feature.notification.api.content.Notification
import org.koin.dsl.module
import org.koin.dsl.onClose

/** Overrides the stored sync engine choice for testing: "1" forces the shared engine, "0" the UT session path. */
internal const val SHARED_SYNC_ENV = "MAIL_DEMO_SHARED_SYNC"

/**
 * Whether sync goes through the shared Thunderbird engine. Read once at start: the environment override wins, then the
 * user's General setting, which is on by default.
 */
internal fun sharedSyncEnabled(stored: Boolean, env: (String) -> String? = System::getenv): Boolean =
    when (env(SHARED_SYNC_ENV)) {
        "1" -> true
        "0" -> false
        else -> stored
    }

private const val AUTO_DOWNLOAD_BYTES = 1024 * 1024
private const val BARRIER_TIMEOUT_SECONDS = 180L
private const val MAX_SEND_ATTEMPTS = 5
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
        // The same sync parameters the UT session uses: manual expunge, remote deletions, 1 MB auto-download.
        expungePolicy = Expunge.EXPUNGE_MANUALLY,
        isSyncRemoteDeletions = true,
        maximumAutoDownloadMessageSize = AUTO_DOWNLOAD_BYTES,
        maximumPolledMessageAge = -1,
        useCompression = false,
    )

/**
 * Serves [UtAccountManager]'s accounts to the shared engine as [LegacyAccount]s. Passwords are read when an operation
 * [begin]s, not on every engine lookup. The engine's own changes (folder delimiter, last refresh) stay in memory.
 */
@Suppress("TooManyFunctions") // The full account manager contract; most members are unsupported.
internal class UtLegacyAccounts(
    private val accounts: UtAccountManager,
    private val stored: UtAccountLegacySettings? = null,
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
            ).let { stored?.apply(it) ?: it }
            if (current == null) base else carryEngineState(base, current)
        }
    }

    private fun carryEngineState(base: LegacyAccount, current: LegacyAccount) = base.copy(
        folderPathDelimiter = current.folderPathDelimiter,
        lastFolderListRefreshTime = current.lastFolderListRefreshTime,
    )

    override fun updateSync(accountId: AccountId, transform: (LegacyAccount) -> LegacyAccount): LegacyAccount? {
        val current = findById(accountId) ?: return null
        val updated = transform(current)
        cache[accountId] = updated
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
 * notification the engine can raise is dropped: the UT app has no notification centre for them.
 */
@Suppress("TooManyFunctions") // One no-op per engine notification.
internal class UtSyncNotifier : SyncNotifier {
    private val counts = ConcurrentHashMap<AccountId, AtomicInteger>()

    /** New messages announced for [account] since the last call. */
    fun drain(account: AccountId): Int = counts.remove(account)?.get() ?: 0

    override fun addNewMailNotification(accountId: AccountId, message: SyncLocalMessage, silent: Boolean) {
        counts.getOrPut(accountId) { AtomicInteger() }.incrementAndGet()
    }

    override fun showCertificateErrorNotification(accountId: AccountId, incoming: Boolean) = Unit
    override fun clearCertificateErrorNotifications(accountId: AccountId, incoming: Boolean) = Unit
    override fun showAuthenticationErrorNotification(accountId: AccountId, incoming: Boolean) = Unit
    override fun clearAuthenticationErrorNotification(accountId: AccountId, incoming: Boolean) = Unit
    override fun showSendingNotification(accountId: AccountId) = Unit
    override fun clearSendingNotification(accountId: AccountId) = Unit
    override fun showSendFailedNotification(accountId: AccountId, exception: Exception) = Unit
    override fun clearSendFailedNotification(accountId: AccountId) = Unit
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
    override fun setFlagForMessages(messageIds: List<Long>, flag: Flag, value: Boolean) = Unit
    override fun setValueForThreads(threadRootIds: List<Long>, flag: Flag, value: Boolean) = Unit
    override fun removeFlagForMessages(messageIds: List<Long>, flag: Flag) = Unit
    override fun removeFlagForThreads(threadRootIds: List<Long>, flag: Flag) = Unit
    override fun hideMessages(messages: List<SyncLocalMessage>) = Unit
    override fun unhideMessages(messages: List<SyncLocalMessage>) = Unit
    override fun isMessageHidden(messageId: Long, folderId: Long): Boolean = false
}

private object QuietNotificationManager : NotificationManager {
    override fun send(notification: Notification): Flow<NotificationCommandOutcome<Notification>> = emptyFlow()
    override fun dismiss(id: NotificationId): Flow<NotificationCommandOutcome<Notification>> = emptyFlow()
    override fun dismiss(notification: Notification): Flow<NotificationCommandOutcome<Notification>> = emptyFlow()
}

private object NoLocalDeletes : LocalDeleteOperationDecider {
    override fun isDeleteImmediately(accountId: AccountId, folderId: Long): Boolean = false
}

private object UtOutboxFolders : OutboxFolderManager {
    override suspend fun getOutboxFolderId(accountId: AccountId, createIfMissing: Boolean): Long =
        throw UnsupportedOperationException("The outbox stays on the UT path")

    override suspend fun createOutboxFolder(accountId: AccountId) =
        throw UnsupportedOperationException("The outbox stays on the UT path")

    override suspend fun hasPendingMessages(accountId: AccountId): Boolean = false
}

private object UtSyncPolicy : SyncPolicy {
    override val maxSendAttempts: Int = MAX_SEND_ATTEMPTS
    override val manualWakeLockTimeoutMillis: Long = WAKE_LOCK_TIMEOUT_MILLIS
    override val identityHeader: String = "X-K9mail-Identity"
    override val isDebug: Boolean = false
}

/** The connections and credentials one engine operation owns; closed when it ends, is cancelled or is retired. */
internal class ActiveOperation(val sockets: CancellableSocketFactory, val resources: MailSessionResources) {
    /** The one flag change the UT queue has asked the engine to apply; nothing else may reach the server. */
    @Volatile var flagGuard: FlagGuard? = null

    /** Why the guard refused the change, for the caller's error. */
    @Volatile var rejection: String? = null
}

internal data class FlagGuard(
    val folder: String,
    val uid: String,
    val flag: Flag,
    val value: Boolean,
    val uidValidity: Long,
) {
    fun describes(folderServerId: String, uids: List<String>, flag: Flag, value: Boolean): Boolean =
        folder == folderServerId && uids == listOf(uid) && this.flag == flag && this.value == value
}

/**
 * Applies the guarded flag change itself, in the same open of the folder that checks its live UIDVALIDITY, as the UT
 * session does. Everything else is the engine's own backend. A change the guard does not describe is refused.
 */
private class GuardedFlagBackend(
    private val delegate: Backend,
    private val active: ActiveOperation,
    private val imap: Lazy<ImapStore>,
) : Backend by delegate {
    override fun setFlag(folderServerId: String, messageServerIds: List<String>, flag: Flag, newState: Boolean) {
        val guard = active.flagGuard
        if (guard == null || !guard.describes(folderServerId, messageServerIds, flag, newState)) {
            active.rejection = "Flag change not requested by the UT queue"
            throw MessagingException(checkNotNull(active.rejection))
        }
        active.resources.ensureActive()
        val remote = imap.value.getFolder(folderServerId)
        try {
            remote.open(OpenMode.READ_WRITE)
            if (remote.getUidValidity() != guard.uidValidity) {
                active.rejection = "Mailbox identity changed; action retained for review"
                throw MessagingException(checkNotNull(active.rejection))
            }
            active.resources.ensureActive()
            remote.setFlags(listOf(remote.getMessage(guard.uid)), setOf(flag), newState)
        } finally {
            remote.close()
        }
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
 * Thunderbird's [MessagingController] driving the UT account stores, behind [sharedSyncEnabled].
 *
 * It is used for what the controller does well: folder lists, mailbox sync and applying a flag. Sending, moves and
 * the safety stores ([PendingFlagStore], [MailMoveStore], [OutgoingMailStore]) stay on the UT path. Two rules keep
 * the controller from acting on its own: it is never asked to `checkMail` (that sends the outbox), and its
 * persisted pending commands are dropped before every call, because the UT flag queue (with its UIDVALIDITY guard)
 * is the only record of intent.
 *
 * Work happens inside an [Operation] from [begin]: it owns the operation's sockets, is cancelled with the caller's
 * [MailOperation], and is retired by [UtAccountManager] when the account is removed or its credentials change,
 * exactly as a [ForegroundMailSession] is.
 */
@Suppress("LongParameterList")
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
) : AutoCloseable {
    private val failures = ConcurrentHashMap<AccountId, String>()
    private val listener = Proxy.newProxyInstance(
        MessagingListener::class.java.classLoader,
        arrayOf(MessagingListener::class.java),
    ) { proxy, method, args ->
        when (method.name) {
            "synchronizeMailboxFailed" -> {
                failures[args[0] as AccountId] = args[2] as? String ?: "failed"
                null
            }

            "equals" -> proxy === args[0]

            "hashCode" -> System.identityHashCode(proxy)

            "toString" -> "UtSharedSync listener"

            else -> null
        }
    } as MessagingListener

    init {
        controller.listeners.add(listener)
    }

    /**
     * Start of one repository operation: re-reads the account's credentials and opens fresh connections owned by
     * [operation]. Waits for any other operation on the same account. Close the result when done.
     */
    fun begin(id: AccountId, operation: MailOperation = MailOperation()): Operation {
        val lock = connections.lock(id)
        lock.lock()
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

        fun refreshFolders() {
            ensureActive()
            dropEngineCommands(id)
            var failure: Exception? = null
            controller.refreshFolderListSynchronous(id) { failure = it }
            // A cancelled or retired operation reports that, not the connection error its closed sockets caused.
            ensureActive()
            failure?.let { throw it }
        }

        fun sync(folder: String) {
            ensureActive()
            dropEngineCommands(id)
            failures.remove(id)
            notifier.drain(id)
            // Like the UT session: a folder's first completed sync only learns what is already there.
            val baseline = StoredFolderBaseline(stores.backendStorage(id))
            val established = baseline.isEstablished(folder)
            controller.synchronizeMailboxBlocking(id, folder)
            ensureActive()
            failures.remove(id)?.let { error(it) }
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
         * Applies [flag] on the server through the engine, refusing it if the folder's live UIDVALIDITY is no longer
         * [uidValidity] (the generation the change was queued against).
         * Returns once the engine has run its queued command;
         * throws if the server did not accept it,
         * leaving nothing behind in the engine's own queue.
         */
        fun applyFlag(folder: String, uid: String, flag: Flag, value: Boolean, uidValidity: Long) {
            ensureActive()
            active.rejection = null
            active.flagGuard = FlagGuard(folder, uid, flag, value, uidValidity)
            try {
                applyGuardedFlag(folder, uid, flag, value)
            } finally {
                active.flagGuard = null
            }
        }

        private fun applyGuardedFlag(folder: String, uid: String, flag: Flag, value: Boolean) {
            val folderId = checkNotNull(stores.get(id).getFolderId(folder)) { "Folder absent from cache" }
            dropEngineCommands(id)
            controller.setFlag(id, folderId, uid, flag, value)
            val done = CountDownLatch(1)
            controller.putBackground("barrier", null) { done.countDown() }
            val finished = done.await(BARRIER_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            ensureActive()
            val leftover = localStores.getInstance(id).pendingCommands
            if (!finished || leftover.isNotEmpty()) {
                dropEngineCommands(id)
                error(active.rejection ?: "Server did not accept the flag change; action retained")
            }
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

    private fun dropEngineCommands(id: AccountId) {
        (localStores.getInstance(id) as UtSyncLocalStore).removePendingCommands()
    }

    override fun close() {
        controller.listeners.remove(listener)
        connections.active.values.toList().forEach { runCatching { it.resources.close() } }
        controller.stop()
    }
}

/** Builds the shared engine over the UT stores. Only called when the switch is on. */
@Suppress("LongParameterList")
internal fun buildUtSharedSync(
    ut: UtAccountManager,
    stores: UtMessageStoreProvider,
    database: MailDatabase,
    sockets: TrustedSocketFactory,
    oauth: OAuthMailAuthentication?,
    logger: Logger,
    featureFlags: FeatureFlagProvider,
    newMail: NewMailNotifier,
    stored: UtAccountLegacySettings? = null,
    notifications: UtAccountNotificationSettings? = null,
    identities: UtIdentityStore? = null,
): UtSharedSync {
    // The sync commands module reads this process-wide hook when it builds pending commands.
    val uidPrefix = UtLocalMessageUidPrefixProvider()
    com.fsck.k9.controller.localMessageUidPrefixProvider = { uidPrefix.get() }
    val accounts = UtLegacyAccounts(ut, stored)
    val connections = UtEngineConnections(sockets)
    val tokens = OAuth2TokenProviderCreator { id ->
        val account = checkNotNull(ut.findById(id)) { "Account not found" }
        // Owned by the running operation, so it is released with it.
        connections.current(id).resources.own(
            checkNotNull(oauth) { "OAuth authentication unavailable" }.tokenProvider(account),
        )
    }

    // Opened only for a guarded flag change, over the running operation's own sockets.
    fun flagGuardStore(id: AccountId, active: ActiveOperation): ImapStore {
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
    // A backend is built over the sockets of the operation running on its account; none runs, none is built.
    val imap = object : BackendFactory {
        override fun createBackend(accountId: AccountId): Backend {
            val active = connections.current(accountId)
            val backend = DefaultImapBackendFactory(
                accountManager = accounts,
                powerManager = UtSyncPlatform,
                idleRefreshManager = UtSyncPlatform,
                backendStorageFactory = storage,
                trustedSocketFactory = connections.current(accountId).sockets,
                oAuth2TokenProviderCreator = tokens,
                clientInfoAppName = "Mail preview",
                clientInfoAppVersion = "0.1",
                logger = logger,
                imapStoreFactory = DefaultImapStoreFactory(),
            ).createBackend(accountId)
            return GuardedFlagBackend(backend, active, lazy { flagGuardStore(accountId, active) })
        }
    }
    val backends = BackendManager(mapOf("imap" to imap), accounts)
    val localStores = UtSyncLocalStoreProvider(stores)
    val notifier = UtSyncNotifier()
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
        utSaveMessageDataCreator(),
        NoLocalDeletes,
        uidPrefix,
        emptyList(),
        featureFlags,
        logger,
        logger,
        QuietNotificationManager,
        UtOutboxFolders,
        accounts,
        UtSyncPolicy,
        UtSyncPlatform,
        ControllerThreadSetup { },
    )
    return UtSharedSync(controller, accounts, ut, stores, localStores, notifier, newMail, backends, connections)
}

/** Loaded only when [sharedSyncEnabled]; without it nothing here is constructed. */
internal fun utSharedSyncDiModule() = module {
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
            stored = get(),
            notifications = get(),
            identities = get(),
        )
    } onClose { it?.close() }
}
