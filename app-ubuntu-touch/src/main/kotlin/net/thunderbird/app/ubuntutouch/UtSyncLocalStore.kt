package net.thunderbird.app.ubuntutouch

import app.k9mail.legacy.mailstore.MessageMapper
import app.k9mail.legacy.message.controller.MessageReference
import com.fsck.k9.controller.MessagingControllerCommands.PendingCommand
import com.fsck.k9.controller.MessagingControllerCommands.PendingMarkAllAsRead
import com.fsck.k9.controller.MessagingControllerCommands.PendingSetFlag
import com.fsck.k9.controller.PendingCommandSerializer
import com.fsck.k9.mail.FetchProfile
import com.fsck.k9.mail.Message
import com.fsck.k9.mail.Multipart
import com.fsck.k9.mail.Part
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mailstore.BinaryMemoryBody
import com.fsck.k9.mailstore.SyncLocalFolder
import com.fsck.k9.mailstore.SyncLocalMessage
import com.fsck.k9.mailstore.SyncLocalStore
import com.fsck.k9.mailstore.SyncLocalStoreProvider
import com.fsck.k9.storage.messages.K9MessageStore
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import net.thunderbird.core.common.exception.MessagingException
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderId
import net.thunderbird.feature.mail.message.MessageId
import net.thunderbird.legacy.sqlite.ContentValues
import net.thunderbird.legacy.sqlite.LockableDatabase

private const val PENDING_COMMANDS_TABLE = "pending_commands"

/**
 * The sync engine's view of a UT account's store: Thunderbird's [K9MessageStore], the same one the UT screens read.
 *
 * Only what the engine needs to download mail and apply flags is implemented. Everything the UT path keeps for itself
 * (moves, deletes, drafts, threads) throws [UnsupportedOperationException] so a stray call fails loudly
 * instead of bypassing the UT safety stores. The Outbox is served here (a local-only folder over Thunderbird's own
 * tables) because Thunderbird's controller sends from it.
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
    private val serializer = PendingCommandSerializer(accountId)

    override val outboxStateRepository: UtOutboxStateRepository = UtOutboxStateRepository(database, accountId)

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

    /** A folder with no server id (the Outbox) is addressed by its row id, under a synthetic server id. */
    override fun getFolder(folderId: FolderId): SyncLocalFolder {
        val serverId = store.getFolderServerId(folderId)
        if (serverId != null) return UtSyncLocalFolder(accountId, store, serverId, database, localUidPrefix)
        if (store.getFolder(folderId) { it.id } == null) throw MessagingException("Folder $folderId does not exist")
        return UtSyncLocalFolder(
            accountId,
            store,
            "$LOCAL_ONLY_SERVER_ID_PREFIX${folderId.legacy()}",
            database,
            localUidPrefix,
            folderId,
        )
    }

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

    override fun setFlag(messageIds: List<MessageId>, flag: Flag, newState: Boolean) =
        store.setFlag(messageIds, flag, newState)

    override fun setFlagForThreads(threadRootIds: List<Long>, flag: Flag, newState: Boolean): Unit =
        unsupported("Threads")

    override fun getFolderIdsAndUids(messageIds: List<MessageId>): Map<FolderId, List<String>> =
        unsupported("Message list actions")

    override fun getFolderIdsAndUidsForThreads(threadRootIds: List<Long>): Map<FolderId, List<String>> =
        unsupported("Message list actions")
}

@Suppress("TooManyFunctions") // SyncLocalFolder contract; the engine paths UT does not use are unsupported.
internal class UtSyncLocalFolder(
    override val accountId: AccountId,
    private val store: K9MessageStore,
    override val serverId: String,
    private val database: LockableDatabase,
    private val localUidPrefix: String,
    /** Set for a local-only folder, which has no server id to look it up by. */
    private val fixedFolderId: FolderId? = null,
) : SyncLocalFolder {
    private val storeFolderId: FolderId? get() = fixedFolderId ?: store.getFolderId(serverId)

    private fun <T> details(read: (app.k9mail.legacy.mailstore.FolderDetailsAccessor) -> T): T =
        (fixedFolderId?.let { id -> store.getFolder(id) { read(it) } } ?: store.getFolder(serverId) { read(it) })
            ?: throw MessagingException("Folder $serverId does not exist")

    override val folderId: FolderId get() = details { it.id }
    override val databaseId: Long get() = folderId.legacy()
    override val name: String get() = details { it.name }
    override val isLocalOnly: Boolean get() = details { it.isLocalOnly }
    override val isVisible: Boolean get() = details { it.isVisible }
    override val isNotificationsEnabled: Boolean get() = details { it.isNotificationsEnabled }
    override val isSyncEnabled: Boolean get() = details { it.isSyncEnabled }
    override val lastChecked: Long get() = details { it.lastChecked } ?: 0L

    override fun open() {
        details { }
    }

    override fun exists(): Boolean = storeFolderId != null

    override fun extractNewMessages(messageServerIds: List<String>): List<String> {
        val known = store.getMessageServerIds(folderId)
        return messageServerIds.filter { it !in known }
    }

    override fun getMessage(uid: String?): SyncLocalMessage? = uid?.let {
        messages("messages.uid = ?", it).firstOrNull() ?: deletedMessage(it)
    }

    override fun getMessage(messageId: MessageId): SyncLocalMessage? =
        messages("messages.id = ?", messageId.legacy().toString()).firstOrNull()

    override fun getMessagesByUids(uids: List<String>): List<SyncLocalMessage> =
        uids.mapNotNull { messages("messages.uid = ?", it).firstOrNull() }

    override fun getMessagesByReference(messageReferences: List<MessageReference>): List<SyncLocalMessage> =
        messageReferences.mapNotNull { messages("messages.uid = ?", it.uid).firstOrNull() }

    override fun getMessages(includeDeleted: Boolean): List<SyncLocalMessage> = messages(null, null)

    override fun getMessages(): List<SyncLocalMessage> = messages(null, null)

    override fun getMessageUidById(messageId: MessageId): String? = store.getMessageServerId(messageId)

    /** Loads each message's headers and body from the store, as Thunderbird's local folder does before sending. */
    override fun fetch(messages: List<SyncLocalMessage>, fetchProfile: FetchProfile) {
        val id = storeFolderId ?: throw MessagingException("Folder $serverId does not exist")
        for (message in messages) {
            val stored =
                store.loadMessage(id, message.uid) ?: throw MessagingException("Message ${message.uid} is gone")
            val bytes = ByteArrayOutputStream().also { stored.writeTo(it) }.toByteArray()
            message.parse(ByteArrayInputStream(bytes), silentEngineLogger)
            keepBodiesReadable(message)
        }
    }

    /**
     * A parsed body lives in a temporary file that is deleted when it is read once. An APPEND reads the message twice
     * (to count it, then to write it), so the bodies are held in memory, as Thunderbird's local messages are.
     */
    private fun keepBodiesReadable(part: Part) {
        when (val body = part.body) {
            is BinaryTempFileBody ->
                part.body =
                    BinaryMemoryBody(body.inputStream.use { it.readBytes() }, body.encoding)

            is Multipart -> body.bodyParts.forEach(::keepBodiesReadable)

            is Message -> keepBodiesReadable(body)
        }
    }

    override fun changeUid(message: SyncLocalMessage) {
        val values = ContentValues().apply { put("uid", message.uid) }
        database.execute(false) { db ->
            db.update("messages", values, "id = ?", arrayOf(message.databaseId.toString()))
        }
    }

    override fun destroyMessages(messages: List<SyncLocalMessage>) {
        val id = storeFolderId ?: return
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
        val id = storeFolderId ?: return
        if (targets.isEmpty()) return
        for (flag in flags) {
            if (flag in LIST_FLAGS) {
                store.setFlag(targets.map { accountId.messageIdOf(it.first) }, flag, value)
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
        val id = storeFolderId ?: return emptyList()
        return database.execute(false) { db ->
            db.query(
                "messages",
                arrayOf("id", "uid"),
                "folder_id = ? AND $where",
                arrayOf(id.legacy().toString(), *args),
                null,
                null,
                "id ASC",
            ).use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getLong(0) to cursor.getString(1).orEmpty()) }
            }
        }
    }

    private fun destroyWhere(where: String, vararg args: String) {
        val id = storeFolderId ?: return
        val uids = rows(where, *args).map { it.second }
        if (uids.isNotEmpty()) store.destroyMessages(id, uids)
    }

    /** A message marked deleted (a move placeholder, or one awaiting the server): hidden, still ours to clean up. */
    private fun deletedMessage(uid: String): SyncLocalMessage? =
        rows("empty = 0 AND deleted = 1 AND uid = ?", uid).firstOrNull()?.let { (messageId, messageUid) ->
            UtSyncLocalMessage(this, accountId.messageIdOf(messageId), messageUid, 0L, setOf(Flag.DELETED))
        }

    private fun messages(where: String?, arg: String?): List<SyncLocalMessage> {
        val id = storeFolderId ?: return emptyList()
        val selection = listOfNotNull("folder_id = ?", where).joinToString(" AND ")
        val mapper = MessageMapper<SyncLocalMessage> { m ->
            val flags = buildSet {
                if (m.isRead) add(Flag.SEEN)
                if (m.isStarred) add(Flag.FLAGGED)
                if (m.isAnswered) add(Flag.ANSWERED)
                if (m.isForwarded) add(Flag.FORWARDED)
            }
            // Only a local-only folder (the Outbox) keeps send flags, and it is small: read them per message.
            val extra = if (fixedFolderId != null) store.getMessageFlags(id, m.messageServerId) else emptySet()
            UtSyncLocalMessage(this, m.id, m.messageServerId, m.threadRoot, flags + extra)
        }
        return store.getMessages(
            selection,
            listOfNotNull(id.legacy().toString(), arg).toTypedArray(),
            "messages.id",
            mapper,
        )
    }
}

internal class UtSyncLocalMessage(
    override val syncFolder: SyncLocalFolder,
    override val id: MessageId,
    messageServerId: String,
    private val root: Long,
    flags: Set<Flag>,
) : SyncLocalMessage() {
    init {
        uid = messageServerId
        flags.forEach { super.setFlag(it, true) }
    }

    override val databaseId: Long get() = id.legacy()
    override val threadId: Long get() = root
    override val rootId: Long get() = root

    override fun makeMessageReference(): MessageReference =
        MessageReference(syncFolder.accountId, syncFolder.folderId, uid)

    override fun setFlagInternal(flag: Flag, set: Boolean) = super.setFlag(flag, set)

    /** Thunderbird's LocalMessage.delete marks the message deleted; the row stays until the server delete is done. */
    override fun delete() = setFlag(Flag.DELETED, true)

    override fun destroy() = syncFolder.destroyMessages(listOf(this))

    /** Like Thunderbird's local message, setting a flag stores it. */
    override fun setFlag(flag: Flag, set: Boolean) {
        syncFolder.setFlags(listOf(this), setOf(flag), set)
    }
}

/** The server id the engine sees for a local-only folder such as the Outbox: it has none in the store. */
internal const val LOCAL_ONLY_SERVER_ID_PREFIX = "K9MAIL_INTERNAL_LOCAL_"

private fun unsupported(what: String): Nothing =
    throw UnsupportedOperationException("$what stays on the UT path; the shared sync engine must not touch it")

/** The flags the message store writes in bulk, by row id. */
private val LIST_FLAGS = setOf(Flag.SEEN, Flag.FLAGGED, Flag.ANSWERED, Flag.FORWARDED)
