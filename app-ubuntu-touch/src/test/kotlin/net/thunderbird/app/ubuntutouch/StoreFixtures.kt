package net.thunderbird.app.ubuntutouch

import com.fsck.k9.backend.api.FolderInfo
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mail.MessageDownloadState
import com.fsck.k9.mail.internet.MimeMessage
import kotlinx.coroutines.runBlocking
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId

/**
 * Seeds Thunderbird's message store the way sync does: through its `K9BackendStorage`, with the folder created
 * first and the message saved with a download state. A message already stored under [uid] is replaced.
 *
 * The caller must have set `BinaryTempFileBody`'s temporary directory (as `initializeMailRuntime` does).
 */
internal fun UtMessageStoreProvider.seedMessage(
    account: AccountId,
    uid: String,
    raw: ByteArray,
    folder: String = "INBOX",
    state: MessageDownloadState = MessageDownloadState.FULL,
    flags: Set<Flag> = emptySet(),
    lastChecked: Long? = 1L,
) = runBlocking {
    val storage = backendStorage(account)
    if (folder !in storage.getFolderServerIds()) {
        val type = if (folder == "INBOX") FolderType.INBOX else FolderType.REGULAR
        storage.createFolderUpdater().use { it.createFolders(listOf(FolderInfo(folder, folder, type))) }
    }
    val backendFolder = storage.getFolder(folder)
    if (backendFolder.isMessagePresent(uid)) backendFolder.destroyMessages(listOf(uid))
    val message = MimeMessage.parseMimeMessage(raw.inputStream(), true, silentEngineLogger).apply {
        this.uid = uid
        flags.forEach { setFlag(it, true) }
    }
    try {
        backendFolder.saveMessage(message, state)
    } finally {
        closeOwnedMimeResources(message)
    }
    lastChecked?.let(backendFolder::setLastChecked)
}

internal fun UtMessageStoreProvider.seedMessage(
    account: AccountId,
    uid: String,
    raw: String,
    folder: String = "INBOX",
    state: MessageDownloadState = MessageDownloadState.FULL,
    flags: Set<Flag> = emptySet(),
    lastChecked: Long? = 1L,
) = seedMessage(account, uid, raw.toByteArray(), folder, state, flags, lastChecked)

/** Runs [block] with [directory] as the place parsed bodies are spooled, restoring the previous one after. */
internal inline fun <T> withBinaryTempDirectory(directory: java.io.File, block: () -> T): T {
    val previous = com.fsck.k9.mail.internet.BinaryTempFileBody.getTempDirectory()
    com.fsck.k9.mail.internet.BinaryTempFileBody.setTempDirectory(directory)
    try {
        return block()
    } finally {
        com.fsck.k9.mail.internet.BinaryTempFileBody.setTempDirectory(previous)
    }
}
