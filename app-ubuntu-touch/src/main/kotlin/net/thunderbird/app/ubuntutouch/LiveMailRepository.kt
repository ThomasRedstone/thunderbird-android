package net.thunderbird.app.ubuntutouch

import app.k9mail.legacy.mailstore.FolderDetailsAccessor
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderRole
import net.thunderbird.feature.mail.message.reader.api.domain.ReplyActions

/** A cached folder; [hidden] is set only where the picker lists it: the user hid it in the folder settings. */
internal data class MailFolder(val id: String, val name: String, val hidden: Boolean = false)
internal data class MailSummary(
    val id: String,
    val subject: String,
    val sender: String,
    val unread: Boolean,
    val starred: Boolean = false,
    val effectiveDate: Long? = null,
    /** Thunderbird's thread root for the message (its `threads` table); null or 0 when it is not threaded. */
    val threadRoot: Long? = null,
    /** The cached preview text Thunderbird stored for the message; empty when it has none. */
    val preview: String = "",
    /** The bare address of the sender, shown instead of [sender] when correspondent names are off. */
    val senderAddress: String = "",
    /** When the server delivered the message (Thunderbird's internal date); the "Arrival" sort uses it. */
    val arrivalDate: Long? = null,
    /** Whether Thunderbird's store marked the message as carrying attachments; the attachment sort uses it. */
    val hasAttachments: Boolean = false,
)
internal data class MailContent(
    val summary: MailSummary,
    val body: String,
    val complete: Boolean,
    val plainText: Boolean = true,
    val attachments: List<MailAttachmentInfo> = emptyList(),
    /** Sanitized display HTML from Thunderbird's extractor; null when only the text body is available. */
    val html: String? = null,
    val recipients: MailRecipients = MailRecipients(),
    val replyActions: ReplyActions? = null,
)

/** Local reads never request credentials or initiate network activity. Blocking methods require an IO caller. */
@Suppress("TooManyFunctions") // Foreground mail and atomic local message actions share one cache contract.
internal interface LiveMailRepository {
    fun source(account: AccountId, folder: String, uid: String, offset: Long): MailSourcePage {
        error("Source inspection is unavailable")
    }
    fun respond(account: AccountId, folder: String, uid: String, mode: ResponseMode): String {
        error("Responses are unavailable")
    }
    fun changeFlag(account: AccountId, folder: String, uid: String, flag: Flag, value: Boolean) {
        error("Message actions are unavailable")
    }
    fun changeFlags(keys: List<MailMessageKey>, flag: Flag, value: Boolean) {
        error("Bulk message actions are unavailable")
    }
    fun discardFlags(account: AccountId) {
        error("Message actions are unavailable")
    }
    fun syncQueuedFlags(accounts: List<AccountId>, operation: MailOperation): FlagSyncResult {
        error("Queued sync is unavailable")
    }
    fun pendingFlags(account: AccountId): Int = 0

    /** Queues SEEN for every unread message of [folder] only; returns how many. Synced later like any flag change. */
    fun markAllRead(account: AccountId, folder: String): Int {
        error("Message actions are unavailable")
    }

    /** Deletes every message of the Trash or Spam [folder] on the server, then syncs it. */
    fun emptyFolder(account: AccountId, folder: String, operation: MailOperation) {
        error("Message actions are unavailable")
    }

    /** The folder a bulk delete or archive files into for [kind], or null when the account has none. */
    fun refileTarget(account: AccountId, kind: RefileKind): String? = null

    /** Files every key (one account and folder) into [target] through the move journal, then syncs both folders. */
    fun refile(keys: List<MailMessageKey>, target: String, operation: MailOperation): RefileResult {
        error("Bulk filing is unavailable")
    }

    // A folder the server has never been checked for has an empty cache, so opening it must sync.
    fun neverChecked(account: AccountId, folder: String): Boolean = false
    fun folders(account: AccountId): List<MailFolder>

    /** Whether [folder] can accept a moved message now: synced against this account connection. Fakes accept any. */
    fun canAcceptMoves(account: AccountId, folder: String): Boolean = true

    /** The account's special folder with [role], or null. Fakes only recognise the Inbox, by its name. */
    fun folderWithRole(account: AccountId, role: FolderRole): MailFolder? =
        if (role ==
            FolderRole.INBOX
        ) {
            folders(account).firstOrNull { it.id.equals("INBOX", ignoreCase = true) }
        } else {
            null
        }
    fun messages(account: AccountId, folder: String): List<MailSummary>
    fun content(account: AccountId, folder: String, uid: String): MailContent
    fun refresh(account: AccountId, folder: String?)
    fun refresh(account: AccountId, folder: String?, operation: MailOperation) = refresh(account, folder)

    /** App start: fetch the account's folder list and sync its Inbox, whatever is already stored. */
    fun refreshStartup(account: AccountId, operation: MailOperation) = refresh(account, null, operation)
    fun download(account: AccountId, folder: String, uid: String)
    fun download(
        account: AccountId,
        folder: String,
        uid: String,
        operation: MailOperation,
    ) = download(account, folder, uid)
}

@Suppress("TooManyFunctions") // Repository contract plus store projections.
internal class PersistentLiveMailRepository(
    private val database: MailDatabase,
    private val sessions: ForegroundMailSessionFactory,
    private val stores: UtMessageStoreProvider,
    private val bodyHtml: MessageBodyHtml? = null,
    /** The shared Thunderbird sync engine; null (the default) keeps the UT session path. */
    private val shared: UtSharedSync? = null,
    /** Needed for the account's special folder roles; without it bulk delete and archive are unavailable. */
    private val accounts: UtAccountManager? = null,
    /** A private directory for reading cached attachments when a forward copies them; null forwards without them. */
    private val attachmentRoot: Path? = null,
) : LiveMailRepository {
    private val actions by lazy { PendingFlagStore(database, stores) }

    override fun source(account: AccountId, folder: String, uid: String, offset: Long): MailSourcePage =
        storedMessageSource(stores, account, folder, uid, offset)

    override fun respond(account: AccountId, folder: String, uid: String, mode: ResponseMode): String =
        ResponseDraftFactory(database, stores, attachmentRoot?.let { CachedAttachmentStore(stores, it) })
            .create(account, folder, uid, mode)

    override fun changeFlag(account: AccountId, folder: String, uid: String, flag: Flag, value: Boolean) =
        actions.enqueue(account, folder, uid, flag, value)

    override fun changeFlags(keys: List<MailMessageKey>, flag: Flag, value: Boolean) =
        actions.enqueueAll(keys, flag, value)

    override fun discardFlags(account: AccountId) = actions.discard(account)

    override fun pendingFlags(account: AccountId): Int = actions.list(account).size

    override fun markAllRead(account: AccountId, folder: String): Int =
        actions.markFolderRead(account, folder, messages(account, folder).filter { it.unread }.map { it.id })

    override fun emptyFolder(account: AccountId, folder: String, operation: MailOperation) {
        val validity = checkNotNull(StoreMailReads(stores).uidValidity(account, folder)) { "Sync this folder first" }
        sessions.open(account, operation).use { it.emptyFolder(folder, validity) }
        // Queued changes to messages that no longer exist would only fail at the next sync.
        actions.discardFolder(account, folder)
        operation.ensureActive()
        refresh(account, folder, operation)
    }

    override fun refileTarget(account: AccountId, kind: RefileKind): String? {
        val role = kind.role
        val owner = accounts?.findById(account)
        return if (role == null || owner == null) null else MailFolderRoleStore(database, stores).read(owner)[role]
    }

    override fun refile(keys: List<MailMessageKey>, target: String, operation: MailOperation): RefileResult {
        val first = keys.firstOrNull() ?: error("Nothing selected")
        val result = sessions.open(first.account, operation).use { session ->
            BulkRefile(MailMoveStore(database, stores)).refile(
                keys,
                target,
                operation,
                MailMoveTransport { move, _, beforeSubmit -> session.move(move, beforeSubmit) },
            )
        }
        // The moves are journaled and confirmed; a failed read-back only leaves the cache stale until the next sync.
        for (folder in listOf(first.folder, target)) {
            operation.ensureActive()
            try {
                refresh(first.account, folder, operation)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (@Suppress("TooGenericExceptionCaught") _: Exception) {
                break
            }
        }
        return result
    }

    override fun folders(account: AccountId): List<MailFolder> {
        // An empty store means nothing has been fetched yet; the older cache never stands in.
        return stores.foldersInDisplayOrder(account, markHidden = true).map { it.second }
    }

    override fun canAcceptMoves(account: AccountId, folder: String): Boolean {
        val owner = accounts?.findById(account) ?: return false
        val reads = StoreMailReads(stores)
        return reads.folderBinding(account, folder) == mailCacheBinding(owner) &&
            (reads.uidValidity(account, folder) ?: 0L) > 0L
    }

    override fun folderWithRole(account: AccountId, role: FolderRole): MailFolder? =
        stores.get(account).getFolders(excludeLocalOnly = true) { MailFolder(it.serverIdOrThrow(), it.name) to it.type }
            .firstOrNull { (_, type) -> type.toDisplayType().name == role.name }?.first

    override fun neverChecked(account: AccountId, folder: String): Boolean {
        val store = stores.get(account)
        // The store alone decides: a folder it lacks, has never synced or holds nothing for counts as never checked.
        val stored = storedFolder(account, folder) { it.id to it.lastChecked }
        return stored == null || stored.value.second == null || store.getMessageCount(stored.value.first) == 0
    }

    override fun messages(account: AccountId, folder: String): List<MailSummary> {
        val store = stores.get(account)
        // With the store open, a folder it lacks has no messages yet; the older cache never stands in.
        val folderId = store.getFolderId(folder)
        return if (folderId == null) emptyList() else storedSummaries(account, folder, folderId, uid = null)
    }

    private fun storedSummaries(account: AccountId, folder: String, folderId: Long, uid: String?): List<MailSummary> =
        stores.get(account).getMessages(
            selection = if (uid == null) "folder_id = ?" else "folder_id = ? AND messages.uid = ?",
            selectionArgs = listOfNotNull(folderId.toString(), uid).toTypedArray(),
            sortOrder = "date DESC, messages.id DESC",
        ) { message ->
            val flags = buildSet {
                if (message.isRead) add(Flag.SEEN)
                if (message.isStarred) add(Flag.FLAGGED)
                if (message.isAnswered) add(Flag.ANSWERED)
                if (message.isForwarded) add(Flag.FORWARDED)
            }.let { actions.overlay(account, folder, message.messageServerId, it) }
            MailSummary(
                message.messageServerId,
                message.subject ?: "(No subject)",
                message.fromAddresses.joinToString { it.toString() },
                Flag.SEEN !in flags,
                Flag.FLAGGED in flags,
                message.messageDate,
                message.threadRoot,
                preview = message.preview.takeIf { it.isPreviewTextAvailable }?.previewText.orEmpty(),
                senderAddress = message.fromAddresses.joinToString { it.address },
                arrivalDate = message.internalDate,
                hasAttachments = message.hasAttachments,
            )
        }

    /** Wraps a value so a missing store folder is distinguishable from a null value read inside it. */
    private class Found<T>(val value: T)

    private fun <T> storedFolder(account: AccountId, folder: String, read: (FolderDetailsAccessor) -> T): Found<T>? =
        stores.get(account).getFolder(folder) { Found(read(it)) }

    override fun content(account: AccountId, folder: String, uid: String): MailContent {
        val readers = stores
        val folderId = checkNotNull(readers.get(account).getFolderId(folder)) { "Folder absent from store" }
        val summary =
            storedSummaries(account, folder, folderId, uid).singleOrNull() ?: error("Message absent from store")
        return readers.withStoredMessage(account, folder, uid) { message ->
            val text = plainTextBody(message)
            val complete = isStoredMessageComplete(message)
            MailContent(
                summary,
                text ?: htmlTextBody(message) ?: "No cached readable body.",
                complete,
                text != null,
                if (complete) attachmentParts(message).map(::attachmentInfoWithSize) else emptyList(),
                bodyHtml?.let { renderer -> runCatching { renderer.render(message) }.getOrNull() },
                mailRecipients(message),
                replyActions(message, AccountSettingsStorage(database).all().find { it.id == account }?.address),
            )
        }
    }

    override fun refresh(account: AccountId, folder: String?) = refresh(account, folder, MailOperation())

    override fun refresh(account: AccountId, folder: String?, operation: MailOperation) {
        if (shared != null) return refreshShared(shared, account, folder, operation)
        sessions.open(account, operation).use {
            it.refreshFolders()
            operation.ensureActive()
            if (folder != null && folder in folderServerIds(account)) {
                it.sync(folder)
                for (action in actions.list(account).filter { action -> action.folder == folder }) {
                    operation.ensureActive()
                    it.setFlag(folder, action.uid, action.flag, action.enabled, action.uidValidity)
                    actions.acknowledge(account, action)
                }
                // Read back acknowledged server flags, including changes made by another client.
                it.sync(folder)
            }
        }
    }

    override fun syncQueuedFlags(accounts: List<AccountId>, operation: MailOperation): FlagSyncResult =
        syncPendingFlagFolders(accounts, operation, { account -> actions.list(account).map { it.folder } }) {
                account,
                folder,
                active,
            ->
            refresh(account, folder, active)
            actions.list(account).none { it.folder == folder }
        }

    override fun download(account: AccountId, folder: String, uid: String) =
        download(account, folder, uid, MailOperation())

    override fun download(account: AccountId, folder: String, uid: String, operation: MailOperation) {
        sessions.open(account, operation).use { it.downloadMessage(folder, uid) }
    }

    private fun refreshShared(engine: UtSharedSync, account: AccountId, folder: String?, operation: MailOperation) {
        engine.begin(account, operation).use { engineOperation ->
            engineOperation.refreshFolders()
            if (folder == null || folder !in folderServerIds(account)) return
            engineOperation.sync(folder)
            // Queued flags go through the engine only while the mailbox generation they were taken against holds.
            for (action in actions.list(account).filter { it.folder == folder }) {
                engineOperation.ensureActive()
                if (!actions.isCurrent(account, action)) continue
                engineOperation.applyFlag(folder, action.uid, action.flag, action.enabled, action.uidValidity)
                actions.acknowledge(account, action)
            }
            engineOperation.sync(folder)
        }
    }

    private fun refreshStartupShared(engine: UtSharedSync, account: AccountId, operation: MailOperation) {
        engine.begin(account, operation).use { engineOperation ->
            engineOperation.refreshFolders()
            inboxServerId(account)?.let { engineOperation.sync(it) }
        }
    }

    private fun folderServerIds(account: AccountId): List<String> =
        stores.get(account).getFolders(excludeLocalOnly = true) { it.serverIdOrThrow() }

    private fun inboxServerId(account: AccountId): String? =
        stores.get(account).getFolders(excludeLocalOnly = true) { it.serverIdOrThrow() to it.type }
            .firstOrNull { it.second == com.fsck.k9.mail.FolderType.INBOX }?.first

    override fun refreshStartup(account: AccountId, operation: MailOperation) {
        if (shared != null) return refreshStartupShared(shared, account, operation)
        sessions.open(account, operation).use {
            it.refreshFolders()
            operation.ensureActive()
            inboxServerId(account)?.let { inbox ->
                it.sync(inbox)
                operation.ensureActive()
            }
        }
    }
}
