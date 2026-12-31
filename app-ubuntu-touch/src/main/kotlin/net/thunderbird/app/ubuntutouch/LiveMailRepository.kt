package net.thunderbird.app.ubuntutouch

import app.k9mail.legacy.mailstore.FolderDetailsAccessor
import app.k9mail.legacy.mailstore.MessageDetailsAccessor
import app.k9mail.legacy.mailstore.MoreMessages
import com.fsck.k9.helper.ListUnsubscribeHelper
import com.fsck.k9.helper.UnsubscribeUri
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import net.thunderbird.app.ubuntutouch.settings.UtPrivacySettings
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderId
import net.thunderbird.feature.mail.folder.FolderRole
import net.thunderbird.feature.mail.folder.LegacyFolderIdFactory
import net.thunderbird.feature.mail.message.reader.api.domain.ReplyActions
import net.thunderbird.feature.search.legacy.LocalMessageSearch
import net.thunderbird.feature.search.legacy.api.MessageSearchField
import net.thunderbird.feature.search.legacy.api.SearchAttribute
import net.thunderbird.feature.search.legacy.quickMessageSearch
import net.thunderbird.feature.search.legacy.sql.SqlWhereClause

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
    /**
     * The display name of a single sender (Thunderbird lists the sender by it); null when the message has several
     * senders or none, or the sender gave no name.
     */
    val senderPersonal: String? = null,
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
    /** Thunderbird's preferred List-Unsubscribe route (mailto before https); null when the message has none. */
    val unsubscribe: UnsubscribeUri? = null,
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

    /** A new local draft from [seed], for the composer; the user sends it. Throws when the seed is not valid. */
    fun composeDraft(account: AccountId, seed: ResponseSeed): String {
        error("Drafts are unavailable")
    }

    /** The Drafts folder whose messages open in the composer (shared engine only), or null. */
    fun editableDraftsFolder(account: AccountId): String? = null

    /** Whether the stored message is whole, so an edit of it needs no download first. */
    fun isDownloaded(account: AccountId, folder: String, uid: String): Boolean = true
    fun changeFlag(account: AccountId, folder: String, uid: String, flag: Flag, value: Boolean) {
        error("Message actions are unavailable")
    }
    fun changeFlags(keys: List<MailMessageKey>, flag: Flag, value: Boolean) {
        error("Bulk message actions are unavailable")
    }
    fun discardFlags(account: AccountId) {
        error("Message actions are unavailable")
    }
    fun syncQueuedFlags(accounts: List<AccountId>, operation: MailOperation): QueuedSyncResult {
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

    /**
     * Files every key (one account and folder) into [target], then syncs both folders. On the shared engine the
     * change is applied locally at once and queued as Thunderbird's own command; otherwise it goes through the move
     * journal.
     */
    fun refile(
        keys: List<MailMessageKey>,
        target: String,
        operation: MailOperation,
        kind: RefileKind = RefileKind.MOVE,
    ): RefileResult {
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

    /** The messages of [folder] matching [query]; blank lists them all. Stores run Thunderbird's own quick search. */
    fun search(account: AccountId, folder: String, query: String, checkActive: () -> Unit): List<MailSummary> =
        searchCachedMail(this, account, folder, query, checkActive)

    /**
     * Thunderbird's search over every folder of the accounts [search] names (all of [accounts] when it names none),
     * each hit keeping its own account and folder. [query] is the text [search] was built from. Stores run [search]
     * as their own SQL; the default lists each folder's matches.
     */
    fun searchStored(
        search: LocalMessageSearch,
        accounts: List<AccountId>,
        query: String,
        checkActive: () -> Unit,
    ): List<CachedMailHit> = searchFolderByFolder(this, search, accounts, query, checkActive)

    /** Whether [account] can ask its server to search, as Thunderbird's "Search on server" does. */
    fun canSearchOnServer(account: AccountId): Boolean = false

    /** Thunderbird's remote search: stores the server's matches in [folder], where [search] then lists them. */
    fun searchOnServer(account: AccountId, folder: String, query: String, operation: MailOperation): Unit =
        throw UnsupportedOperationException("Server search is not available")

    /** Whether the server holds messages of [folder] beyond its visible limit (Thunderbird's `moreMessages`). */
    fun hasMoreMessages(account: AccountId, folder: String): Boolean = false

    /** Thunderbird's "Load more messages": raises [folder]'s visible limit by the display count and syncs it. */
    fun loadMore(account: AccountId, folder: String, operation: MailOperation): Unit =
        throw UnsupportedOperationException("Loading more messages is not available")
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
    private val stores: UtMessageStoreProvider,
    private val bodyHtml: MessageBodyHtml? = null,
    /** The shared Thunderbird sync engine: Thunderbird's controller, stores and pending commands. */
    private val shared: UtSharedSync,
    /** Needed for the account's special folder roles; without it bulk delete and archive are unavailable. */
    private val accounts: UtAccountManager? = null,
    /** A private directory for reading cached attachments when a forward copies them; null forwards without them. */
    private val attachmentRoot: Path? = null,
    private val privacy: () -> UtPrivacySettings = { UtPrivacySettings() },
) : LiveMailRepository {
    private val migration = LegacyWriteMigration(database, stores, shared, accounts)

    /** The shared engine, after the account's unsent changes from the retired UT path have been handed to it (once). */
    private fun engine(account: AccountId): UtSharedSync = shared.also { migration.migrate(account) }

    override fun source(account: AccountId, folder: String, uid: String, offset: Long): MailSourcePage =
        storedMessageSource(stores, account, folder, uid, offset)

    @Suppress("ReturnCount") // One early exit per way of opening a message in the composer.
    override fun respond(account: AccountId, folder: String, uid: String, mode: ResponseMode): String {
        val factory = ResponseDraftFactory(
            database,
            stores,
            attachmentRoot?.let { CachedAttachmentStore(stores, it) },
            privacy,
            bodyHtml,
        )
        if (mode == ResponseMode.EDIT_AS_NEW) return factory.editAsNew(account, folder, uid)
        if (mode != ResponseMode.EDIT_DRAFT) return factory.create(account, folder, uid, mode)
        val mirror = ComposerDraftMirror(database, shared)
        val (draft, messageId) = factory.openDraft(account, folder, uid) { mirror.outgoingFor(account, it) }
        mirror.link(account, draft, messageId)
        return draft
    }

    override fun composeDraft(account: AccountId, seed: ResponseSeed): String =
        OutgoingMailStore(database).create(account, seed).id

    override fun editableDraftsFolder(account: AccountId): String? =
        folderWithRole(account, FolderRole.DRAFTS)?.id

    override fun isDownloaded(account: AccountId, folder: String, uid: String): Boolean =
        stores.withStoredMessage(account, folder, uid) { isStoredMessageComplete(it) }

    override fun changeFlag(account: AccountId, folder: String, uid: String, flag: Flag, value: Boolean) {
        require(flag == Flag.SEEN || flag == Flag.FLAGGED)
        engine(account).setFlags(account, folder, listOf(uid), flag, value)
    }

    override fun changeFlags(keys: List<MailMessageKey>, flag: Flag, value: Boolean) {
        require(keys.isNotEmpty() && keys.size <= MAX_MAIL_SELECTION && keys.distinct().size == keys.size)
        require(flag == Flag.SEEN || flag == Flag.FLAGGED)
        keys.groupBy { it.account to it.folder }.forEach { (place, group) ->
            engine(place.first).setFlags(place.first, place.second, group.map { it.uid }, flag, value)
        }
    }

    override fun discardFlags(account: AccountId) {
        engine(account).discardFlagCommands(account)
    }

    override fun pendingFlags(account: AccountId): Int =
        engine(account).pendingCount(account)

    override fun markAllRead(account: AccountId, folder: String): Int =
        engine(account).markFolderRead(account, folder)

    override fun emptyFolder(account: AccountId, folder: String, operation: MailOperation) {
        emptyFolderShared(engine(account), account, folder, operation)
    }

    override fun refileTarget(account: AccountId, kind: RefileKind): String? {
        val role = kind.role
        val owner = accounts?.findById(account)
        return if (role == null || owner == null) null else MailFolderRoleStore(database, stores).read(owner)[role]
    }

    private fun emptyFolderShared(engine: UtSharedSync, account: AccountId, folder: String, operation: MailOperation) {
        val owner = checkNotNull(accounts?.findById(account)) { "Account not found" }
        val roles = MailFolderRoleStore(database, stores).read(owner)
        val role = listOf(MailFolderRole.TRASH, MailFolderRole.SPAM).firstOrNull { roles[it] == folder }
        checkNotNull(role) { "Only Trash and Spam can be emptied" }
        engine.emptyFolder(account, folder, role)
        operation.ensureActive()
        // Send it now if there is a connection; a command the server does not take stays queued for the next sync.
        sendQueued(engine, account, listOf(folder), operation)
    }

    /** Sends the engine's queued commands, then reads [folders] back. False when something stays queued. */
    private fun sendQueued(
        engine: UtSharedSync,
        account: AccountId,
        folders: List<String>,
        op: MailOperation,
    ): Boolean =
        engine.begin(account, op).use { engineOperation ->
            val flushed = engineOperation.flush()
            for (folder in folders) {
                engineOperation.ensureActive()
                if (folder in folderServerIds(account)) engineOperation.sync(folder)
            }
            flushed
        }

    override fun refile(
        keys: List<MailMessageKey>,
        target: String,
        operation: MailOperation,
        kind: RefileKind,
    ): RefileResult {
        val first = keys.firstOrNull() ?: error("Nothing selected")
        return refileShared(engine(first.account), keys, target, kind, operation)
    }

    // Applied to the cache at once; the server hears of it on the next connection, in the order it was asked.
    private fun refileShared(
        engine: UtSharedSync,
        keys: List<MailMessageKey>,
        target: String,
        kind: RefileKind,
        operation: MailOperation,
    ): RefileResult {
        val first = keys.first()
        require(keys.size <= MAX_MAIL_SELECTION && keys.distinct().size == keys.size)
        require(
            keys.all {
                it.account == first.account && it.folder == first.folder
            },
        ) { "Select messages from one folder" }
        engine.refile(first.account, first.folder, keys.map { it.uid }, kind, target)
        operation.ensureActive()
        val sent = try {
            sendQueued(engine, first.account, listOf(first.folder, target), operation)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (@Suppress("TooGenericExceptionCaught") _: Exception) {
            false
        }
        return if (sent) RefileResult(moved = keys.size) else RefileResult(pending = keys.size, engineQueued = true)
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

    /**
     * Thunderbird's message list search (sender, to, cc, bcc, subject or contents of the stored messages), built by
     * [quickMessageSearch] and run by the store as its own SQL. Search text the store cannot run (a malformed
     * full-text expression) falls back to the literal cached search, so typing never fails the list.
     */
    override fun search(account: AccountId, folder: String, query: String, checkActive: () -> Unit): List<MailSummary> {
        require(query.length <= MAX_SEARCH_LENGTH) { "Search is too long" }
        checkActive()
        val folderId = stores.get(account).getFolderId(folder)
        val found = when {
            query.isBlank() -> messages(account, folder)
            folderId == null -> emptyList()
            else -> storedSearch(account, folder, folderId, query, checkActive)
        }
        checkActive()
        return found
    }

    /**
     * [search] (Thunderbird's [quickMessageSearch], with its account and folder conditions) run once per account over
     * all of its folders instead of folder by folder. A blank [query] lists everything; text the store cannot run
     * falls back to the literal folder-by-folder search.
     */
    @Suppress("TooGenericExceptionCaught", "SwallowedException") // Unrunnable search text is not a failure.
    override fun searchStored(
        search: LocalMessageSearch,
        accounts: List<AccountId>,
        query: String,
        checkActive: () -> Unit,
    ): List<CachedMailHit> {
        require(query.length <= MAX_SEARCH_LENGTH) { "Search is too long" }
        checkActive()
        val named = search.accountIds
        val targets = (if (search.searchAllAccounts()) accounts else accounts.filter { it in named }).distinct()
        val clause = if (query.isBlank()) {
            null
        } else {
            SqlWhereClause.Builder().withConditions(search.conditions).build()
        }
        return targets.flatMap { account ->
            checkActive()
            try {
                storedHits(account, clause?.selection ?: "1 = 1", clause?.selectionArgs.orEmpty().toTypedArray())
            } catch (unsupported: Exception) {
                checkActive()
                searchFolderByFolder(this, search, listOf(account), query, checkActive)
            }
        }.also { checkActive() }
    }

    private fun storedHits(account: AccountId, selection: String, selectionArgs: Array<String>): List<CachedMailHit> {
        val folders = stores.foldersInDisplayOrder(account, markHidden = true).associate { (id, folder) ->
            id to folder
        }
        return stores.get(account).getMessages(
            selection = selection,
            selectionArgs = selectionArgs,
            sortOrder = SUMMARY_ORDER,
        ) { message ->
            folders[message.folderId]?.let { CachedMailHit(account, it, summaryOf(account, it.id, message)) }
        }
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException") // Unrunnable search text is not a failure.
    private fun storedSearch(
        account: AccountId,
        folder: String,
        folderId: FolderId,
        query: String,
        checkActive: () -> Unit,
    ): List<MailSummary> {
        val search = quickMessageSearch(query)
        search.and(MessageSearchField.FOLDER, folderId.toString(), SearchAttribute.EQUALS)
        val clause = SqlWhereClause.Builder().withConditions(search.conditions).build()
        return try {
            summaries(account, folder, clause.selection, clause.selectionArgs.toTypedArray())
        } catch (unsupported: Exception) {
            checkActive()
            searchCachedMail(this, account, folder, query, checkActive)
        }
    }

    private fun storedSummaries(
        account: AccountId,
        folder: String,
        folderId: FolderId,
        uid: String?,
    ): List<MailSummary> =
        summaries(
            account,
            folder,
            if (uid == null) "folder_id = ?" else "folder_id = ? AND messages.uid = ?",
            listOfNotNull(LegacyFolderIdFactory.toLegacyId(folderId).toString(), uid).toTypedArray(),
        )

    private fun summaries(
        account: AccountId,
        folder: String,
        selection: String,
        selectionArgs: Array<String>,
    ): List<MailSummary> =
        stores.get(account).getMessages(
            selection = selection,
            selectionArgs = selectionArgs,
            sortOrder = SUMMARY_ORDER,
        ) { message -> summaryOf(account, folder, message) }

    private fun summaryOf(account: AccountId, folder: String, message: MessageDetailsAccessor): MailSummary {
        val flags = buildSet {
            if (message.isRead) add(Flag.SEEN)
            if (message.isStarred) add(Flag.FLAGGED)
            if (message.isAnswered) add(Flag.ANSWERED)
            if (message.isForwarded) add(Flag.FORWARDED)
        }
        return MailSummary(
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
            senderPersonal = message.fromAddresses.singleOrNull()?.personal?.takeIf { it.isNotBlank() },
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
                ListUnsubscribeHelper.getPreferredListUnsubscribeUri(message),
            )
        }
    }

    override fun refresh(account: AccountId, folder: String?) = refresh(account, folder, MailOperation())

    override fun refresh(account: AccountId, folder: String?, operation: MailOperation) {
        refreshShared(shared, account, folder, operation)
    }

    override fun syncQueuedFlags(accounts: List<AccountId>, operation: MailOperation): QueuedSyncResult =
        syncPendingFlagFolders(
            accounts,
            operation,
            { account -> if (engine(account).pendingCount(account) == 0) emptyList() else listOf("") },
        ) { account, _, active -> sendQueued(shared, account, emptyList(), active) }

    override fun hasMoreMessages(account: AccountId, folder: String): Boolean =
        storedFolder(account, folder) { it.moreMessages == MoreMessages.TRUE }?.value == true

    override fun loadMore(account: AccountId, folder: String, operation: MailOperation) {
        engine(account).begin(account, operation).use { it.loadMore(folder) }
    }

    override fun canSearchOnServer(account: AccountId): Boolean = true

    override fun searchOnServer(account: AccountId, folder: String, query: String, operation: MailOperation) {
        require(query.isNotBlank() && query.length <= MAX_SEARCH_LENGTH) { "Search text is not valid" }
        engine(account).begin(account, operation).use { it.searchRemote(folder, query.trim()) }
    }

    override fun download(account: AccountId, folder: String, uid: String) =
        download(account, folder, uid, MailOperation())

    override fun download(account: AccountId, folder: String, uid: String, operation: MailOperation) {
        engine(account).begin(account, operation).use { it.downloadMessage(folder, uid) }
    }

    private fun refreshShared(engine: UtSharedSync, account: AccountId, folder: String?, operation: MailOperation) {
        engine.begin(account, operation).use { engineOperation ->
            engineOperation.refreshFolders()
            if (folder == null || folder !in folderServerIds(account)) return
            engineOperation.sync(folder)
            // Sync already sends the engine's queued commands before it reads the folder back.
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
        refreshStartupShared(shared, account, operation)
    }
}

private const val SUMMARY_ORDER = "date DESC, messages.id DESC"
