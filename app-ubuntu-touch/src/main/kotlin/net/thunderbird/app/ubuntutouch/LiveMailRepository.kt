package net.thunderbird.app.ubuntutouch

import app.k9mail.legacy.mailstore.FolderDetailsAccessor
import com.fsck.k9.mail.Message
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.message.reader.api.domain.ReplyActions

internal data class MailFolder(val id: String, val name: String)
internal data class MailSummary(
    val id: String,
    val subject: String,
    val sender: String,
    val unread: Boolean,
    val starred: Boolean = false,
    val effectiveDate: Long? = null,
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

    // A folder the server has never been checked for has an empty cache, so opening it must sync.
    fun neverChecked(account: AccountId, folder: String): Boolean = false
    fun folders(account: AccountId): List<MailFolder>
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

@Suppress("TooManyFunctions") // Repository contract plus cache projections.
internal class PersistentLiveMailRepository(
    private val database: MailDatabase,
    private val sessions: ForegroundMailSessionFactory,
    private val bodyHtml: MessageBodyHtml? = null,
    private val stores: UtMessageStoreProvider? = null,
) : LiveMailRepository {
    private val actions by lazy { PendingFlagStore(database, stores) }

    override fun source(account: AccountId, folder: String, uid: String, offset: Long): MailSourcePage =
        storedMessageSource(requireStores("Source inspection"), account, folder, uid, offset)

    override fun respond(account: AccountId, folder: String, uid: String, mode: ResponseMode): String =
        ResponseDraftFactory(database, requireStores("Responses")).create(account, folder, uid, mode)

    private fun requireStores(use: String) = checkNotNull(stores) { "$use is unavailable without the message store" }

    override fun changeFlag(account: AccountId, folder: String, uid: String, flag: Flag, value: Boolean) =
        actions.enqueue(account, folder, uid, flag, value)

    override fun changeFlags(keys: List<MailMessageKey>, flag: Flag, value: Boolean) =
        actions.enqueueAll(keys, flag, value)

    override fun discardFlags(account: AccountId) = actions.discard(account)

    override fun pendingFlags(account: AccountId): Int = actions.list(account).size

    override fun folders(account: AccountId): List<MailFolder> {
        val store = stores?.get(account)
            ?: return database.query(
                "SELECT server_id,name FROM folders WHERE account=? ORDER BY name",
                account.toString(),
            ) { MailFolder(getText(0), getText(1)) }
        // With the store open, an empty store means nothing has been fetched yet; the older cache never stands in.
        return store.getFolders(excludeLocalOnly = true) { MailFolder(it.serverIdOrThrow(), it.name) }
            .sortedBy { it.name }
    }

    override fun neverChecked(account: AccountId, folder: String): Boolean {
        val store = stores?.get(account) ?: return neverCheckedInOlderCache(account, folder)
        // The store alone decides: a folder it lacks, has never synced or holds nothing for counts as never checked.
        val stored = storedFolder(account, folder) { it.id to it.lastChecked }
        return stored == null || stored.value.second == null || store.getMessageCount(stored.value.first) == 0
    }

    private fun neverCheckedInOlderCache(account: AccountId, folder: String): Boolean {
        val checked = storedFolder(account, folder) { it.lastChecked }
        if (checked != null) return checked.value == null
        return folder in storage(account).getFolderServerIds() &&
            storage(account).getFolder(folder).lastChecked() == null
    }

    override fun messages(account: AccountId, folder: String): List<MailSummary> {
        val store = stores?.get(account) ?: return messagesInOlderCache(account, folder)
        // With the store open, a folder it lacks has no messages yet; the older cache never stands in.
        val folderId = store.getFolderId(folder)
        return if (folderId == null) emptyList() else storedSummaries(account, folder, folderId, uid = null)
    }

    private fun storedSummaries(account: AccountId, folder: String, folderId: Long, uid: String?): List<MailSummary> =
        checkNotNull(stores).get(account).getMessages(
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
            )
        }

    private fun messagesInOlderCache(account: AccountId, folder: String): List<MailSummary> {
        val cached = storage(account).getFolder(folder)
        return cached.getAllMessagesAndEffectiveDates().entries.sortedByDescending {
            it.value ?: 0L
        }.map { (uid, date) ->
            cached.withCachedMessage(uid) { message -> summary(account, folder, cached, uid, message, date) }
        }
    }

    /** Wraps a value so a missing store folder is distinguishable from a null value read inside it. */
    private class Found<T>(val value: T)

    private fun <T> storedFolder(account: AccountId, folder: String, read: (FolderDetailsAccessor) -> T): Found<T>? =
        stores?.get(account)?.getFolder(folder) { Found(read(it)) }

    override fun content(account: AccountId, folder: String, uid: String): MailContent {
        // Only a repository built without the store (server-search results, which sync does not yet write to it)
        // still reads the older cache.
        val readers = stores ?: return contentInOlderCache(account, folder, uid)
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

    private fun contentInOlderCache(account: AccountId, folder: String, uid: String): MailContent {
        val cached = storage(account).getFolder(folder)
        return cached.withCachedMessage(uid) { message ->
            val text = plainTextBody(message)
            val complete = Flag.X_DOWNLOADED_FULL in cached.getMessageFlags(uid)
            MailContent(
                summary(account, folder, cached, uid, message, cached.getAllMessagesAndEffectiveDates()[uid]),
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

    private fun folderServerIds(account: AccountId): List<String> =
        stores?.get(account)?.getFolders(excludeLocalOnly = true) { it.serverIdOrThrow() }
            ?: storage(account).getFolderServerIds()

    private fun inboxServerId(account: AccountId): String? =
        stores?.get(account)?.getFolders(excludeLocalOnly = true) { it.serverIdOrThrow() to it.type }
            ?.firstOrNull { it.second == com.fsck.k9.mail.FolderType.INBOX }?.first

    override fun refreshStartup(account: AccountId, operation: MailOperation) {
        sessions.open(account, operation).use {
            it.refreshFolders()
            operation.ensureActive()
            inboxServerId(account)?.let { inbox ->
                it.sync(inbox)
                operation.ensureActive()
            }
        }
    }

    private fun storage(account: AccountId) = PersistentBackendStorage(database, account.toString())

    private fun summary(
        account: AccountId,
        name: String,
        folder: PersistentBackendFolder,
        uid: String,
        message: Message,
        effectiveDate: Long?,
    ): MailSummary {
        val flags = actions.overlay(account, name, uid, folder.getMessageFlags(uid))
        return MailSummary(
            uid,
            message.subject ?: "(No subject)",
            message.from?.joinToString { it.toString() }.orEmpty(),
            Flag.SEEN !in flags,
            Flag.FLAGGED in flags,
            effectiveDate,
        )
    }
}
