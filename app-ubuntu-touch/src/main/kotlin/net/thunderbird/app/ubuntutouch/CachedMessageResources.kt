package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.Message
import com.fsck.k9.mail.Multipart
import com.fsck.k9.mail.Part
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.internet.MimeMessage
import java.io.IOException
import java.nio.file.Files
import java.util.Collections
import java.util.IdentityHashMap
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId

/**
 * Reassembles a stored message with Thunderbird's own part-tree rebuild
 * ([com.fsck.k9.storage.messages.K9MessageStore.loadMessage]).
 * The bodies are the store's own (in memory or its attachment files), so nothing here needs releasing; the
 * callback must still return detached data.
 */
internal fun <T> UtMessageStoreProvider.withStoredMessage(
    account: AccountId,
    folder: String,
    uid: String,
    read: (MimeMessage) -> T,
): T {
    val store = get(account)
    val folderId = checkNotNull(store.getFolderId(folder)) { "Folder absent from store" }
    return read(checkNotNull(store.loadMessage(folderId, uid)) { "Message absent from store" })
}

/**
 * Thunderbird's test for a message it can show whole (`MessageViewInfoExtractor`): downloaded in full and no part
 * missing.
 */
internal fun isStoredMessageComplete(message: Message): Boolean =
    message.isSet(Flag.X_DOWNLOADED_FULL) && !engineMessageExtractor.hasMissingParts(message)

/** The callback must return detached data, never the parsed Message/Part/Body or an open body stream. */
internal fun <T> PersistentBackendFolder.withCachedMessage(uid: String, read: (Message) -> T): T {
    val message = checkNotNull(readMessage(uid)) { "Message absent from cache" }
    return OwnedMimeResources(message).use { read(it.message) }
}

/** Owns a fresh parse or fetched envelope; callers must retain sole ownership. */
private class OwnedMimeResources(val message: Message) : AutoCloseable {
    override fun close() {
        val pending = ArrayDeque<Part>().apply { add(message) }
        val visited = Collections.newSetFromMap(IdentityHashMap<Part, Boolean>())
        var failure: IOException? = null
        while (pending.isNotEmpty()) {
            val part = pending.removeLast()
            if (!visited.add(part)) continue
            try {
                when (val body = part.body) {
                    is Multipart -> pending.addAll(body.bodyParts)

                    is Message -> pending.add(body)

                    // Decoder streams can intentionally retain this file. All consumers have finished here.
                    is BinaryTempFileBody -> body.file?.toPath()?.let { Files.deleteIfExists(it) }
                }
            } catch (exception: IOException) {
                if (failure == null) failure = exception else failure.addSuppressed(exception)
            }
        }
        failure?.let { throw IllegalStateException("Unable to release cached message resources", it) }
    }
}

/** Only for a newly fetched message owned solely by the caller, after detached fields are copied. */
internal fun closeOwnedMimeResources(message: Message) = OwnedMimeResources(message).close()
