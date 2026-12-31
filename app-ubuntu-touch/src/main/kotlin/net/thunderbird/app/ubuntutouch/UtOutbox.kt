package net.thunderbird.app.ubuntutouch

import com.fsck.k9.backend.api.Backend
import com.fsck.k9.mail.AuthenticationFailedException
import com.fsck.k9.mail.CertificateValidationException
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mail.Message
import com.fsck.k9.mail.MessageDownloadState
import com.fsck.k9.mail.internet.MimeMessage
import com.fsck.k9.mail.transport.smtp.NegativeSmtpReplyException
import com.fsck.k9.mailstore.OutboxState
import com.fsck.k9.mailstore.SaveMessageDataCreator
import com.fsck.k9.mailstore.SendState
import com.fsck.k9.mailstore.SyncOutboxStateRepository
import com.fsck.k9.mailstore.toDatabaseFolderType
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.thunderbird.components.core.outcome.Outcome
import net.thunderbird.core.common.exception.MessagingException
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderId
import net.thunderbird.feature.mail.folder.LegacyFolderIdFactory
import net.thunderbird.feature.mail.folder.api.OutboxFolderManager
import net.thunderbird.feature.mail.message.LegacyMessageIdFactory
import net.thunderbird.feature.mail.message.MessageId
import net.thunderbird.legacy.sqlite.ContentValues
import net.thunderbird.legacy.sqlite.LockableDatabase
import net.thunderbird.legacy.sqlite.SQLiteDatabase
import net.thunderbird.legacy.sqlite.getIntOrThrow
import net.thunderbird.legacy.sqlite.getLongOrThrow
import net.thunderbird.legacy.sqlite.getStringOrNull
import net.thunderbird.legacy.sqlite.getStringOrThrow

/** Opens the error text of an outbox message whose delivery cannot be ruled out; a resend may duplicate it. */
internal const val UNCERTAIN_PREFIX = "Delivery unknown: "

internal fun AccountId.folderIdOf(legacyId: Long): FolderId = LegacyFolderIdFactory.of(value, legacyId)

internal fun AccountId.messageIdOf(legacyId: Long): MessageId = LegacyMessageIdFactory.of(value, legacyId)

internal fun MessageId.legacy(): Long = LegacyMessageIdFactory.toLegacyId(this)

internal fun FolderId.legacy(): Long = LegacyFolderIdFactory.toLegacyId(this)

private const val OUTBOX_FOLDER_NAME = "Outbox"
private const val OUTBOX_VISIBLE_LIMIT = 100
private const val OUTBOX_ID_PREFIX = "ob:"
private const val COLUMN_ID = 0
private const val COLUMN_UID = 1
private const val COLUMN_MESSAGE_ID = 2
private const val COLUMN_STATE = 3
private const val COLUMN_ERROR = 4
private const val COLUMN_SUBJECT = 5

/**
 * Thunderbird's Outbox folder in the UT message store: a local-only folder of type "outbox", found by type and created
 * on first use exactly as `LocalStore.createLocalFolder` does (the folder insert is the same, only its home differs).
 */
internal class UtOutboxFolders(
    private val stores: UtMessageStoreProvider,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : OutboxFolderManager {
    private val cache = ConcurrentHashMap<AccountId, FolderId>()

    override suspend fun getOutboxFolderId(accountId: AccountId): FolderId =
        withContext(io) {
            cache[accountId] ?: find(accountId)?.also { cache[accountId] = it }
                ?: create(accountId).also { cache[accountId] = it }
        }

    override suspend fun createOutboxFolder(accountId: AccountId): Outcome<FolderId, Exception> =
        withContext(io) {
            try {
                Outcome.Success(find(accountId) ?: create(accountId)).also { cache[accountId] = it.data }
            } catch (@Suppress("TooGenericExceptionCaught") failure: Exception) {
                Outcome.Failure(failure)
            }
        }

    override suspend fun hasPendingMessages(accountId: AccountId): Boolean = withContext(io) {
        val folder = find(accountId) ?: return@withContext false
        stores.database(accountId).execute(false) { db ->
            db.rawQuery(
                "SELECT COUNT(*) FROM messages WHERE folder_id = ? AND empty = 0 AND deleted = 0",
                arrayOf(folder.legacy().toString()),
            ).use { it.moveToFirst() && it.getLong(0) > 0 }
        }
    }

    /** The Outbox folder id, or null when the account has none yet. */
    fun find(accountId: AccountId): FolderId? = cache[accountId] ?: stores.database(accountId).execute(false) { db ->
        db.findOutbox(accountId)
    }

    private fun SQLiteDatabase.findOutbox(accountId: AccountId): FolderId? =
        rawQuery("SELECT id FROM folders WHERE type = ?", arrayOf(FolderType.OUTBOX.toDatabaseFolderType()))
            .use { if (it.moveToFirst()) accountId.folderIdOf(it.getLong(0)) else null }

    // The engine and the drawer each hold one of these; looking again inside the write keeps the Outbox single.
    private fun create(accountId: AccountId): FolderId = stores.database(accountId).execute(true) { db ->
        db.findOutbox(accountId)?.let { return@execute it }
        val values = ContentValues().apply {
            put("name", OUTBOX_FOLDER_NAME)
            putNull("server_id")
            put("local_only", 1)
            put("type", FolderType.OUTBOX.toDatabaseFolderType())
            put("visible_limit", OUTBOX_VISIBLE_LIMIT)
            put("more_messages", app.k9mail.legacy.mailstore.MoreMessages.UNKNOWN.databaseName)
            put("visible", true)
        }
        accountId.folderIdOf(db.insert("folders", null, values))
    }
}

/** Thunderbird's `outbox_state` bookkeeping over the UT message database. */
@OptIn(ExperimentalTime::class)
internal class UtOutboxStateRepository(
    private val database: LockableDatabase,
    private val accountId: AccountId,
    private val clock: Clock = Clock.System,
) : SyncOutboxStateRepository {
    override fun getOutboxState(messageId: MessageId): OutboxState = database.execute(false) { db ->
        db.query(
            TABLE,
            COLUMNS,
            "message_id = ?",
            arrayOf(messageId.legacy().toString()),
            null,
            null,
            null,
        ).use { cursor ->
            check(cursor.moveToFirst()) { "No outbox_state entry for message with id ${messageId.legacy()}" }
            OutboxState(
                SendState.fromDatabaseName(cursor.getStringOrThrow("send_state")),
                cursor.getIntOrThrow("number_of_send_attempts"),
                cursor.getStringOrNull("error"),
                cursor.getLongOrThrow("error_timestamp"),
            )
        }
    }

    override fun initializeOutboxState(messageId: MessageId) {
        database.execute(false) { db ->
            val values = ContentValues().apply {
                put("message_id", messageId.legacy())
                put("send_state", SendState.READY.databaseName)
            }
            db.insert(TABLE, null, values)
        }
    }

    override fun removeOutboxState(messageId: MessageId) {
        database.execute(false) { db -> db.delete(TABLE, "message_id = ?", arrayOf(messageId.legacy().toString())) }
    }

    override fun incrementSendAttempts(messageId: MessageId) = addAttempts(messageId, 1)

    override fun decrementSendAttempts(messageId: MessageId) = addAttempts(messageId, -1)

    private fun addAttempts(messageId: MessageId, delta: Int) {
        database.execute(false) { db ->
            db.execSQL(
                "UPDATE $TABLE SET number_of_send_attempts = number_of_send_attempts + ? WHERE message_id = ?",
                arrayOf<Any?>(delta, messageId.legacy().toString()),
            )
        }
    }

    override fun setSendAttemptError(messageId: MessageId, errorMessage: String) {
        database.execute(false) { db ->
            val values = ContentValues().apply {
                put("send_state", SendState.ERROR.databaseName)
                put("error_timestamp", clock.now().toEpochMilliseconds())
                put("error", errorMessage)
            }
            db.update(TABLE, values, "message_id = ?", arrayOf(messageId.legacy().toString()))
        }
    }

    override fun setSendAttemptsExceeded(messageId: MessageId) {
        database.execute(false) { db ->
            val values = ContentValues().apply {
                put("send_state", SendState.RETRIES_EXCEEDED.databaseName)
                put("error_timestamp", clock.now().toEpochMilliseconds())
                putNull("error")
            }
            db.update(TABLE, values, "message_id = ?", arrayOf(messageId.legacy().toString()))
        }
    }

    /**
     * Makes the message sendable again at the user's request. Its attempt count restarts; an earlier uncertain
     * delivery stays on record in the error text, so a later plain failure is still treated as uncertain.
     */
    fun release(messageId: MessageId) {
        database.execute(false) { db ->
            db.execSQL(
                "UPDATE $TABLE SET send_state = ?, number_of_send_attempts = 0, " +
                    "error = CASE WHEN error LIKE ? THEN error ELSE NULL END WHERE message_id = ?",
                arrayOf<Any?>(SendState.READY.databaseName, "$UNCERTAIN_PREFIX%", messageId.legacy().toString()),
            )
        }
    }

    private companion object {
        const val TABLE = "outbox_state"
        val COLUMNS = arrayOf("send_state", "number_of_send_attempts", "error_timestamp", "error")
    }
}

/** What the SMTP transport reported for one message in the current run; absent means no record. */
internal class SendLedger {
    private data class Entry(val definite: Boolean, val text: String)

    private val entries = ConcurrentHashMap<String, Entry>()

    fun record(account: AccountId, messageId: String?, failure: Throwable) {
        if (messageId != null) entries["$account|$messageId"] = Entry(isDefinite(failure), describe(failure))
    }

    fun clear(account: AccountId) = entries.keys.removeIf { it.startsWith("$account|") }

    /** A refusal before the message body was accepted proves nothing was delivered. Anything else may have been. */
    fun isDefinite(account: AccountId, messageId: String?): Boolean? = entries["$account|$messageId"]?.definite

    fun text(account: AccountId, messageId: String?): String? = entries["$account|$messageId"]?.text

    private fun isDefinite(failure: Throwable): Boolean = when (failure) {
        is NegativeSmtpReplyException, is AuthenticationFailedException, is CertificateValidationException,
        is MailOperationCancelledException,
        -> true

        is MessagingException -> !failure.isPermanentFailure

        else -> false
    }

    private fun describe(failure: Throwable): String =
        generateSequence(failure) { it.cause }.last().message?.takeIf { it.isNotBlank() }
            ?: "The server did not accept the message"
}

/** The engine's backend, recording what SMTP said about each message so an outcome can be classified. */
internal class RecordingSendBackend(
    private val account: AccountId,
    private val delegate: Backend,
    private val ledger: SendLedger,
) : Backend by delegate {
    override fun sendMessage(message: Message) {
        try {
            delegate.sendMessage(message)
        } catch (@Suppress("TooGenericExceptionCaught") failure: Throwable) {
            ledger.record(account, message.messageId, failure)
            throw failure
        }
    }
}

/**
 * The Ubuntu Touch view of Thunderbird's Outbox. Messages are saved the way `MessagingController.sendMessage`
 * saves them (message data, flags, `outbox_state`) but are never sent from here: sending runs only when the user asks,
 * inside [UtSharedSync.Operation.sendOutbox], so nothing leaves the phone behind the user's back.
 */
@Suppress("TooManyFunctions", "LongParameterList")
internal class UtOutbox(
    private val stores: UtMessageStoreProvider,
    private val folders: UtOutboxFolders,
    private val states: (AccountId) -> UtOutboxStateRepository,
    private val creator: SaveMessageDataCreator,
    private val ledger: SendLedger,
    private val legacy: OutgoingMailStore?,
) {
    private val migrated = ConcurrentHashMap.newKeySet<AccountId>()

    /** Saves [message] in the Outbox as sendable and returns its item id. */
    fun enqueue(account: AccountId, message: MimeMessage): String {
        val folder = folders.find(account) ?: kotlinx.coroutines.runBlocking { folders.getOutboxFolderId(account) }
        message.setFlag(Flag.SEEN, true)
        val data = creator.createSaveMessageData(message, MessageDownloadState.FULL, null)
        val id = stores.get(account).saveLocalMessage(folder, data, null)
        states(account).initializeOutboxState(id)
        return itemId(id.legacy())
    }

    fun list(account: AccountId): List<OutgoingMail> {
        migrate(account)
        return rows(account).map { it.toMail(account) }
    }

    fun find(account: AccountId, id: String): OutgoingMail? = list(account).firstOrNull { it.id == id }

    fun isOutboxId(id: String): Boolean = id.startsWith(OUTBOX_ID_PREFIX)

    /** Makes one failed or uncertain message sendable again; an uncertain one needs [acknowledge]. */
    fun release(account: AccountId, id: String, acknowledge: Boolean) {
        val row = checkNotNull(rows(account).firstOrNull { itemId(it.id) == id }) { "Message is not in the Outbox" }
        check(row.state != SendState.READY) { "Message is already waiting to be sent" }
        check(!row.uncertain || acknowledge) { "An earlier uncertain delivery requires an explicit decision" }
        val folder = checkNotNull(folders.find(account))
        val store = stores.get(account)
        store.setMessageFlag(folder, row.uid, Flag.X_SEND_FAILED, false)
        store.setMessageFlag(folder, row.uid, Flag.X_SEND_IN_PROGRESS, false)
        states(account).release(account.messageIdOf(row.id))
    }

    /** Clears the ledger before a run and turns an attempt a crash interrupted into an uncertain error. */
    fun prepare(account: AccountId) {
        migrate(account)
        ledger.clear(account)
        settle(account)
    }

    /**
     * After a run, every message whose attempt started (`X_SEND_IN_PROGRESS`) and is still in the Outbox failed or was
     * interrupted. It stops in [SendState.ERROR] with the server's reason: a plain error when the ledger proves the
     * server refused it, an uncertain one otherwise (including when nothing was recorded, e.g. the process died).
     * Nothing in ERROR is sent again until the user releases it.
     */
    fun settle(account: AccountId) {
        val folder = folders.find(account) ?: return
        val store = stores.get(account)
        for (row in rows(account)) {
            if (Flag.X_SEND_IN_PROGRESS !in store.getMessageFlags(folder, row.uid)) continue
            val definite = ledger.isDefinite(account, row.messageId) == true
            val reason = ledger.text(account, row.messageId) ?: "The attempt was interrupted"
            val text = if (definite && !row.uncertain) reason else UNCERTAIN_PREFIX + reason
            states(account).setSendAttemptError(account.messageIdOf(row.id), text)
            store.setMessageFlag(folder, row.uid, Flag.X_SEND_IN_PROGRESS, false)
        }
        ledger.clear(account)
    }

    /** Ids of messages still waiting to be sent. */
    fun waiting(account: AccountId): List<String> =
        rows(account).filter { it.state == SendState.READY }.map { itemId(it.id) }

    private class Row(
        val id: Long,
        val uid: String,
        val messageId: String?,
        val state: SendState,
        val error: String?,
        val subject: String?,
    ) {
        val uncertain get() = error?.startsWith(UNCERTAIN_PREFIX) == true
    }

    private fun rows(account: AccountId): List<Row> {
        val folder = folders.find(account) ?: return emptyList()
        return stores.database(account).execute(false) { db ->
            db.rawQuery(
                "SELECT m.id, m.uid, m.message_id, o.send_state, o.error, m.subject FROM messages m " +
                    "JOIN outbox_state o ON o.message_id = m.id " +
                    "WHERE m.folder_id = ? AND m.empty = 0 AND m.deleted = 0 ORDER BY m.id DESC",
                arrayOf(folder.legacy().toString()),
            ).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        add(
                            Row(
                                id = cursor.getLong(COLUMN_ID),
                                uid = cursor.getString(COLUMN_UID).orEmpty(),
                                messageId = cursor.getString(COLUMN_MESSAGE_ID),
                                state = SendState.fromDatabaseName(cursor.getString(COLUMN_STATE).orEmpty()),
                                error = cursor.getString(COLUMN_ERROR),
                                subject = cursor.getString(COLUMN_SUBJECT),
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun Row.toMail(account: AccountId): OutgoingMail {
        val message = stores.get(account).loadMessage(checkNotNull(folders.find(account)), uid)
        val addresses = { type: Message.RecipientType ->
            message?.getRecipients(type).orEmpty().joinToString(", ") { it.address }
        }
        return OutgoingMail(
            id = itemId(id),
            recipients = addresses(Message.RecipientType.TO),
            subject = subject.orEmpty(),
            body = message?.let { plainTextBody(it) }.orEmpty(),
            messageId = messageId.orEmpty(),
            state = when {
                state == SendState.READY -> OutgoingState.QUEUED
                uncertain -> OutgoingState.UNCERTAIN
                else -> OutgoingState.FAILED
            },
            hasUncertainAttempt = uncertain,
            cc = addresses(Message.RecipientType.CC),
            bcc = addresses(Message.RecipientType.BCC),
            error = error?.removePrefix(UNCERTAIN_PREFIX),
        )
    }

    private fun itemId(row: Long) = "$OUTBOX_ID_PREFIX$row"

    fun rowOf(id: String): Long = id.removePrefix(OUTBOX_ID_PREFIX).toLong()

    private fun migrate(account: AccountId) {
        if (account in migrated || legacy == null) return
        synchronized(this) {
            if (account in migrated) return
            val store = stores.get(account)
            if (store.getExtraString(HANDED_OVER_KEY) == null) {
                handOver(account, legacy)
                store.setExtraString(HANDED_OVER_KEY, "1")
            }
            migrated += account
        }
    }

    /**
     * One-time hand-over of the UT outbox ([OutgoingMailStore]) to Thunderbird's. Each stored message is saved in the
     * Outbox first and only then removed from the old table, so a crash between the two is repaired by the
     * Message-ID check on the next start instead of sending twice. Nothing is sent here: a message that was never
     * attempted becomes sendable (the user still presses Send), anything that may have been delivered is parked as an
     * uncertain error, the old duplicate-risk rule.
     */
    private fun handOver(account: AccountId, old: OutgoingMailStore) {
        val known = rows(account).mapNotNull { it.messageId }.toSet()
        for (entry in old.handOverCandidates(account)) {
            val message = MimeMessage.parseMimeMessage(entry.mime.inputStream(), true, silentEngineLogger)
            if (message.messageId !in known) {
                val id = rowOf(enqueue(account, message))
                if (entry.state != OutgoingState.QUEUED || entry.hasUncertainAttempt) {
                    val text = UNCERTAIN_PREFIX.takeIf { entry.risky }.orEmpty() +
                        "Left over from the previous version"
                    states(account).setSendAttemptError(account.messageIdOf(id), text)
                }
            }
            old.handedOver(account, entry.id)
        }
    }

    private companion object {
        const val HANDED_OVER_KEY = "utOutboxHandedOver"
    }
}
