package net.thunderbird.app.ubuntutouch

import app.k9mail.legacy.mailstore.MessageMapper
import app.k9mail.legacy.message.controller.MessageReference
import com.fsck.k9.controller.MessagingControllerCommands.PendingCommand
import com.fsck.k9.controller.MessagingControllerCommands.PendingMarkAllAsRead
import com.fsck.k9.controller.MessagingControllerCommands.PendingSetFlag
import com.fsck.k9.controller.PendingCommandSerializer
import com.fsck.k9.mail.FetchProfile
import com.fsck.k9.mail.Part
import com.fsck.k9.mailstore.OutboxState
import com.fsck.k9.mailstore.SyncLocalFolder
import com.fsck.k9.mailstore.SyncLocalMessage
import com.fsck.k9.mailstore.SyncLocalStore
import com.fsck.k9.mailstore.SyncLocalStoreProvider
import com.fsck.k9.mailstore.SyncOutboxStateRepository
import com.fsck.k9.storage.messages.K9MessageStore
import net.thunderbird.core.common.exception.MessagingException
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId
import net.thunderbird.legacy.sqlite.ContentValues
import net.thunderbird.legacy.sqlite.LockableDatabase

private const val PENDING_COMMANDS_TABLE = "pending_commands"

/**
 * The sync engine's view of a UT account's store: Thunderbird's [K9MessageStore], the same one the UT screens read.
 *
 * Only what the engine needs to download mail and apply flags is implemented. Everything the UT path keeps for itself
 * (outbox, moves, deletes, drafts, threads) throws [UnsupportedOperationException] so a stray call fails loudly
 * instead of bypassing the UT safety stores.
 */
internal class UtSyncLocalStoreProvider(
    private val stores: UtMessageStoreProvider,
    private val localUidPrefix: String = UtLocalMessageUidPrefixProvider().get(),
) : SyncLocalStoreProvider {
    override fun getInstance(accountId: AccountId): SyncLocalStore =
        UtSyncLocalStore(accountId, stores.get(accountId), stores.database(accountId), localUidPrefix)
}

internal class UtSyncLocalStore(
    private val accountId: AccountId,
    private val store: K9MessageStore,
    private val database: LockableDatabase,
    private val localUidPrefix: String = UtLocalMessageUidPrefixProvider().get(),
) : SyncLocalStore {
    private val serializer = PendingCommandSerializer.getInstance()

    override val outboxStateRepository: SyncOutboxStateRepository = UnsupportedOutboxState

    override val pendingCommands: List<PendingCommand>
        get() = database.execute(false) { db ->
            db.query(PENDING_COMMANDS_TABLE, arrayOf("id", "command", "data"), null, null, null, null, "id ASC")
                .use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) {
                            add(serializer.unserialize(cursor.getLong(0), cursor.getString(1), cursor.getString(2)))
                        }
                    }
                }
        }

    override fun getFolder(serverId: String?): SyncLocalFolder =
        UtSyncLocalFolder(
            accountId,
            store,
            checkNotNull(serverId) { "Folder server id is required" },
            database,
            localUidPrefix,
        )

    override fun getFolder(folderId: Long): SyncLocalFolder = UtSyncLocalFolder(
        accountId,
        store,
        store.getFolderServerId(folderId) ?: throw MessagingException("Folder $folderId does not exist"),
        database,
        localUidPrefix,
    )

    override fun getPersonalNamespaces(forceListAll: Boolean): List<SyncLocalFolder> =
        store.getFolders(excludeLocalOnly = false) { it.serverId }.filterNotNull().map { getFolder(it) }

    override fun addPendingCommand(command: PendingCommand) {
        val values = ContentValues().apply {
            put("command", command.commandName)
            put("data", serializer.serialize(command))
        }
        database.execute(false) { db -> db.insert(PENDING_COMMANDS_TABLE, "command", values) }
    }

    override fun removePendingCommand(command: PendingCommand) {
        database.execute(false) { db ->
            db.delete(PENDING_COMMANDS_TABLE, "id = ?", arrayOf(command.databaseId.toString()))
        }
    }

    /** Drops the queued flag commands (the user discarded the queued changes); the next sync restores server state. */
    fun removeFlagCommands() {
        pendingCommands.filter { it is PendingSetFlag || it is PendingMarkAllAsRead }.forEach(::removePendingCommand)
    }

    override fun getMessagesInThread(rootId: Long): List<SyncLocalMessage> = unsupported("Threads")

    override fun setFlag(messageIds: List<Long>, flag: Flag, newState: Boolean) =
        store.setFlag(messageIds, flag, newState)

    override fun setFlagForThreads(threadRootIds: List<Long>, flag: Flag, newState: Boolean): Unit =
        unsupported("Threads")

    override fun getFolderIdsAndUids(messageIds: List<Long>, threadedList: Boolean): Map<Long, List<String>> =
        unsupported("Message list actions")
}

@Suppress("TooManyFunctions") // SyncLocalFolder contract; the engine paths UT does not use are unsupported.
internal class UtSyncLocalFolder(
    override val accountId: AccountId,
    private val store: K9MessageStore,
    override val serverId: String,
    private val database: LockableDatabase,
    private val localUidPrefix: String,
) : SyncLocalFolder {
    private val folderId: Long? get() = store.getFolderId(serverId)

    private fun <T> details(read: (app.k9mail.legacy.mailstore.FolderDetailsAccessor) -> T): T =
        store.getFolder(serverId) { read(it) } ?: throw MessagingException("Folder $serverId does not exist")

    override val databaseId: Long get() = details { it.id }
    override val name: String get() = details { it.name }
    override val isLocalOnly: Boolean get() = details { it.isLocalOnly }
    override val isVisible: Boolean get() = details { it.isVisible }
    override val isNotificationsEnabled: Boolean get() = details { it.isNotificationsEnabled }
    override val isSyncEnabled: Boolean get() = details { it.isSyncEnabled }
    override val lastChecked: Long get() = details { it.lastChecked } ?: 0L

    override fun open() {
        details { }
    }

    override fun exists(): Boolean = folderId != null

    override fun extractNewMessages(messageServerIds: List<String>): List<String> {
        val known = store.getMessageServerIds(databaseId)
        return messageServerIds.filter { it !in known }
    }

    override fun getMessage(uid: String?): SyncLocalMessage? = uid?.let {
        messages("messages.uid = ?", it).firstOrNull() ?: deletedMessage(it)
    }

    override fun getMessage(messageId: Long): SyncLocalMessage? =
        messages("messages.id = ?", messageId.toString()).firstOrNull()

    override fun getMessagesByUids(uids: List<String>): List<SyncLocalMessage> =
        uids.mapNotNull { messages("messages.uid = ?", it).firstOrNull() }

    override fun getMessagesByReference(messageReferences: List<MessageReference>): List<SyncLocalMessage> =
        messageReferences.mapNotNull { messages("messages.uid = ?", it.uid).firstOrNull() }

    override fun getMessages(includeDeleted: Boolean): List<SyncLocalMessage> = messages(null, null)

    override fun getMessages(): List<SyncLocalMessage> = messages(null, null)

    override fun getMessageUidById(id: Long): String? = store.getMessageServerId(id)

    override fun fetch(messages: List<SyncLocalMessage>, fetchProfile: FetchProfile): Unit =
        unsupported("Local fetch")

    override fun changeUid(message: SyncLocalMessage) {
        val values = ContentValues().apply { put("uid", message.uid) }
        database.execute(false) { db ->
            db.update("messages", values, "id = ?", arrayOf(message.databaseId.toString()))
        }
    }

    override fun destroyMessages(messages: List<SyncLocalMessage>) {
        val id = folderId ?: return
        store.destroyMessages(id, messages.map { it.uid })
    }

    override fun destroyLocalOnlyMessages() = destroyWhere("uid LIKE ?", "$localUidPrefix%")

    /** Messages marked deleted, including the placeholders a move leaves behind. */
    override fun destroyDeletedMessages() = destroyWhere("empty = 0 AND deleted = 1")

    override fun clearAllMessages() = destroyWhere("empty = 0")

    override fun setFlags(messages: List<SyncLocalMessage>, flags: Set<Flag>, value: Boolean) {
        writeFlags(messages.map { it.databaseId to it.uid }, flags, value)
        messages.forEach { message -> flags.forEach { message.setFlagInternal(it, value) } }
    }

    override fun setFlags(flags: Set<Flag>, value: Boolean) {
        writeFlags(rows("empty = 0"), flags, value)
    }

    /** The store writes the four list flags in bulk by row id; any other (Deleted) one message at a time by uid. */
    private fun writeFlags(targets: List<Pair<Long, String>>, flags: Set<Flag>, value: Boolean) {
        val id = folderId ?: return
        if (targets.isEmpty()) return
        for (flag in flags) {
            if (flag in LIST_FLAGS) {
                store.setFlag(targets.map { it.first }, flag, value)
            } else {
                targets.forEach { store.setMessageFlag(id, it.second, flag, value) }
            }
        }
    }

    override fun addPartToMessage(message: SyncLocalMessage, part: Part): Unit = unsupported("Local parts")

    override fun equals(other: Any?): Boolean =
        other is UtSyncLocalFolder && other.accountId == accountId && other.serverId == serverId

    override fun hashCode(): Int = 31 * accountId.hashCode() + serverId.hashCode()

    private fun rows(where: String, vararg args: String): List<Pair<Long, String>> {
        val id = folderId ?: return emptyList()
        return database.execute(false) { db ->
            db.query(
                "messages",
                arrayOf("id", "uid"),
                "folder_id = ? AND $where",
                arrayOf(id.toString(), *args),
                null,
                null,
                "id ASC",
            ).use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getLong(0) to cursor.getString(1).orEmpty()) }
            }
        }
    }

    private fun destroyWhere(where: String, vararg args: String) {
        val id = folderId ?: return
        val uids = rows(where, *args).map { it.second }
        if (uids.isNotEmpty()) store.destroyMessages(id, uids)
    }

    /** A message marked deleted (a move placeholder, or one awaiting the server): hidden, still ours to clean up. */
    private fun deletedMessage(uid: String): SyncLocalMessage? =
        rows("empty = 0 AND deleted = 1 AND uid = ?", uid).firstOrNull()?.let { (messageId, messageUid) ->
            UtSyncLocalMessage(this, messageId, messageUid, 0L, setOf(Flag.DELETED))
        }

    private fun messages(where: String?, arg: String?): List<SyncLocalMessage> {
        val id = folderId ?: return emptyList()
        val selection = listOfNotNull("folder_id = ?", where).joinToString(" AND ")
        val mapper = MessageMapper<SyncLocalMessage> { m ->
            val flags = buildSet {
                if (m.isRead) add(Flag.SEEN)
                if (m.isStarred) add(Flag.FLAGGED)
                if (m.isAnswered) add(Flag.ANSWERED)
                if (m.isForwarded) add(Flag.FORWARDED)
            }
            UtSyncLocalMessage(this, m.id, m.messageServerId, m.threadRoot, flags)
        }
        return store.getMessages(
            selection,
            listOfNotNull(id.toString(), arg).toTypedArray(),
            "messages.id",
            mapper,
        )
    }
}

internal class UtSyncLocalMessage(
    override val syncFolder: SyncLocalFolder,
    override val databaseId: Long,
    messageServerId: String,
    private val root: Long,
    flags: Set<Flag>,
) : SyncLocalMessage() {
    init {
        uid = messageServerId
        flags.forEach { super.setFlag(it, true) }
    }

    override val threadId: Long get() = root
    override val rootId: Long get() = root

    override fun makeMessageReference(): MessageReference =
        MessageReference(syncFolder.accountId, syncFolder.databaseId, uid)

    override fun setFlagInternal(flag: Flag, set: Boolean) = super.setFlag(flag, set)

    override fun delete() = destroy()

    override fun destroy() = syncFolder.destroyMessages(listOf(this))

    /** Like Thunderbird's local message, setting a flag stores it. */
    override fun setFlag(flag: Flag, set: Boolean) {
        syncFolder.setFlags(listOf(this), setOf(flag), set)
    }
}

private object UnsupportedOutboxState : SyncOutboxStateRepository {
    override fun getOutboxState(messageId: Long): OutboxState = unsupported("The outbox")
    override fun initializeOutboxState(messageId: Long): Unit = unsupported("The outbox")
    override fun removeOutboxState(messageId: Long): Unit = unsupported("The outbox")
    override fun incrementSendAttempts(messageId: Long): Unit = unsupported("The outbox")
    override fun decrementSendAttempts(messageId: Long): Unit = unsupported("The outbox")
    override fun setSendAttemptError(messageId: Long, errorMessage: String): Unit = unsupported("The outbox")
    override fun setSendAttemptsExceeded(messageId: Long): Unit = unsupported("The outbox")
}

private fun unsupported(what: String): Nothing =
    throw UnsupportedOperationException("$what stays on the UT path; the shared sync engine must not touch it")

/** The flags the message store writes in bulk, by row id. */
private val LIST_FLAGS = setOf(Flag.SEEN, Flag.FLAGGED, Flag.ANSWERED, Flag.FORWARDED)
