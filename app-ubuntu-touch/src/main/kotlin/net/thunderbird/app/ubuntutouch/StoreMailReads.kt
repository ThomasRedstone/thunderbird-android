package net.thunderbird.app.ubuntutouch

import app.k9mail.legacy.mailstore.RemoteFolderTypeMapper
import com.fsck.k9.mail.internet.MimeMessage
import java.io.ByteArrayOutputStream
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.api.RemoteFolder

private const val UID_VALIDITY_KEY = "imapUidValidity"
private const val SUBJECT_LIMIT = 65536

/**
 * The reads the move, flag, sent-copy and search code makes of Thunderbird's own store, keyed by the folder and
 * message server ids that UT-only state uses. Nothing here touches the old cache tables.
 */
@Suppress("TooManyFunctions") // One small read per question the callers ask of a folder or message.
internal class StoreMailReads(private val stores: UtMessageStoreProvider) {
    /** Every non-local folder of the account, as the store holds it. */
    fun folders(account: AccountId): List<MailFolder> =
        stores.get(account).getFolders(excludeLocalOnly = true) { MailFolder(it.serverIdOrThrow(), it.name) }

    /** The server ids of the folders the user hid in the folder settings. */
    fun hiddenFolders(account: AccountId): Set<String> =
        stores.get(account).getFolders(excludeLocalOnly = true) { it.serverIdOrThrow() to it.isVisible }
            .filterNot { it.second }.map { it.first }.toSet()

    /** The folders in the shape Thunderbird's special-folder selection takes. */
    fun remoteFolders(account: AccountId): List<RemoteFolder> =
        stores.get(account).getFolders(excludeLocalOnly = true) {
            RemoteFolder(it.id, it.serverIdOrThrow(), it.name, with(RemoteFolderTypeMapper) { it.type.toFolderType() })
        }

    fun hasFolder(account: AccountId, folder: String): Boolean = stores.get(account).getFolderId(folder) != null

    fun isPresent(account: AccountId, folder: String, uid: String): Boolean {
        val store = stores.get(account)
        val folderId = store.getFolderId(folder) ?: return false
        return store.isMessagePresent(folderId, uid)
    }

    fun uids(account: AccountId, folder: String): Set<String> {
        val store = stores.get(account)
        return store.getFolderId(folder)?.let(store::getMessageServerIds).orEmpty()
    }

    fun uidValidity(account: AccountId, folder: String): Long? {
        val store = stores.get(account)
        return store.getFolderId(folder)?.let { store.getFolderExtraNumber(it, UID_VALIDITY_KEY) }
    }

    fun folderBinding(account: AccountId, folder: String): String? {
        val store = stores.get(account)
        return store.getFolderId(folder)?.let { store.getFolderExtraString(it, CACHE_BINDING_KEY) }
    }

    fun flags(account: AccountId, folder: String, uid: String): Set<Flag> {
        val store = stores.get(account)
        val folderId = checkNotNull(store.getFolderId(folder)) { "Folder absent from cache" }
        return store.getMessageFlags(folderId, uid)
    }

    /** The decoded Subject of a stored message: empty when it has none, null when it is implausibly large. */
    fun subject(account: AccountId, folder: String, uid: String): String? {
        val store = stores.get(account)
        val folderId = store.getFolderId(folder) ?: return null
        val value = store.getHeaders(folderId, uid, setOf("Subject")).firstOrNull()?.value.orEmpty()
        return value.takeIf { it.length < SUBJECT_LIMIT }
            ?.let { MimeMessage().apply { setHeader("Subject", it) }.subject.orEmpty() }
    }

    fun effectiveDate(account: AccountId, folder: String, uid: String): Long? {
        val store = stores.get(account)
        return store.getFolderId(folder)?.let { store.getAllMessagesAndEffectiveDates(it)[uid] }
    }

    /** The message as Thunderbird's store reassembles it from its parts. */
    fun raw(account: AccountId, folder: String, uid: String): ByteArray? {
        val store = stores.get(account)
        val message = store.getFolderId(folder)?.let { store.loadMessage(it, uid) } ?: return null
        return ByteArrayOutputStream().also { message.writeTo(it) }.toByteArray()
    }
}
