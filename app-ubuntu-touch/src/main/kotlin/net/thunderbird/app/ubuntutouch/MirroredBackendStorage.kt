package net.thunderbird.app.ubuntutouch

import com.fsck.k9.backend.api.BackendFolder
import com.fsck.k9.backend.api.BackendFolderUpdater
import com.fsck.k9.backend.api.BackendStorage
import com.fsck.k9.backend.api.FolderInfo
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mail.Message
import com.fsck.k9.mail.MessageDownloadState
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.internet.MimeMessage
import java.nio.file.Files
import java.util.Date
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId

/**
 * Sync writes land in Thunderbird's own store ([primary], a `K9BackendStorage`) and are replayed into the older
 * [mirror] cache, which the move, source, export, attachment and search paths still read until they move to the
 * store. Every read the sync engine makes is answered by the primary, so the mirror can never steer a sync.
 *
 * A failure in either store propagates; the primary is written first. An install that predates the store already
 * has folders and messages in the mirror, so mirror writes tolerate those rows already existing.
 */
internal class MirroredBackendStorage(
    private val primary: BackendStorage,
    private val mirror: BackendStorage,
    private val origins: MirrorOrigins? = null,
) : BackendStorage {
    override fun getFolder(folderServerId: String): BackendFolder =
        MirroredBackendFolder(
            primary.getFolder(folderServerId),
            mirror.getFolder(folderServerId),
            origins?.at(folderServerId),
        )

    override fun getFolderServerIds(): List<String> = primary.getFolderServerIds()

    override fun createFolderUpdater(): BackendFolderUpdater =
        Updater(primary.createFolderUpdater(), mirror, origins)

    override fun getExtraString(name: String): String? = primary.getExtraString(name)

    override fun setExtraString(name: String, value: String) {
        primary.setExtraString(name, value)
        mirror.setExtraString(name, value)
    }

    override fun getExtraNumber(name: String): Long? = primary.getExtraNumber(name)

    override fun setExtraNumber(name: String, value: Long) {
        primary.setExtraNumber(name, value)
        mirror.setExtraNumber(name, value)
    }

    private class Updater(
        private val primary: BackendFolderUpdater,
        private val mirror: BackendStorage,
        private val origins: MirrorOrigins?,
    ) : BackendFolderUpdater {
        override fun createFolders(folders: List<FolderInfo>): Set<Long> {
            val created = primary.createFolders(folders)
            val known = mirror.getFolderServerIds().toSet()
            mirror.createFolderUpdater().use {
                it.createFolders(folders.filter { folder -> folder.serverId !in known })
            }
            return created
        }

        override fun deleteFolders(folderServerIds: List<String>) {
            primary.deleteFolders(folderServerIds)
            origins?.forgetFolders(folderServerIds)
            val known = mirror.getFolderServerIds().toSet()
            mirror.createFolderUpdater().use { it.deleteFolders(folderServerIds.filter { id -> id in known }) }
        }

        override fun changeFolder(folderServerId: String, name: String, type: FolderType) {
            primary.changeFolder(folderServerId, name, type)
            if (folderServerId in mirror.getFolderServerIds()) {
                mirror.createFolderUpdater().use { it.changeFolder(folderServerId, name, type) }
            }
        }

        override fun close() = primary.close()
    }
}

@Suppress("TooManyFunctions") // One delegating member per BackendFolder operation.
internal class MirroredBackendFolder(
    private val primary: BackendFolder,
    private val mirror: BackendFolder,
    private val origins: FolderOrigins? = null,
) : BackendFolder {
    override val name: String get() = primary.name
    override val visibleLimit: Int get() = primary.visibleLimit

    override fun getMessageServerIds(): Set<String> = primary.getMessageServerIds()
    override fun getAllMessagesAndEffectiveDates(): Map<String, Long?> = primary.getAllMessagesAndEffectiveDates()

    override fun destroyMessages(messageServerIds: List<String>) {
        primary.destroyMessages(messageServerIds)
        mirror.destroyMessages(messageServerIds)
        origins?.forget(messageServerIds)
    }

    override fun clearAllMessages() {
        primary.clearAllMessages()
        mirror.clearAllMessages()
        origins?.forgetAll()
    }

    override fun getMoreMessages(): BackendFolder.MoreMessages = primary.getMoreMessages()

    override fun setMoreMessages(moreMessages: BackendFolder.MoreMessages) {
        primary.setMoreMessages(moreMessages)
        mirror.setMoreMessages(moreMessages)
    }

    override fun setLastChecked(timestamp: Long) {
        primary.setLastChecked(timestamp)
        mirror.setLastChecked(timestamp)
    }

    override fun setStatus(status: String?) {
        primary.setStatus(status)
        mirror.setStatus(status)
    }

    override fun isMessagePresent(messageServerId: String): Boolean = primary.isMessagePresent(messageServerId)
    override fun getMessageFlags(messageServerId: String): Set<Flag> = primary.getMessageFlags(messageServerId)

    override fun setMessageFlag(messageServerId: String, flag: Flag, value: Boolean) {
        primary.setMessageFlag(messageServerId, flag, value)
        if (mirror.isMessagePresent(messageServerId)) mirror.setMessageFlag(messageServerId, flag, value)
    }

    override suspend fun saveMessage(message: Message, downloadState: MessageDownloadState) {
        // A downloaded body can be read only once (its temporary file goes when the stream closes), so the message
        // is written to one private file and each store saves its own parse of it. Nothing is held in memory.
        val copyFile = Files.createTempFile(BinaryTempFileBody.getTempDirectory().toPath(), "mirror", ".eml")
        try {
            Files.newOutputStream(copyFile).use { message.writeTo(it) }
            fun copy() = Files.newInputStream(copyFile).use {
                MimeMessage.parseMimeMessage(it, true, silentEngineLogger)
            }
                .also {
                    it.uid = message.uid
                    it.internalDate = message.internalDate
                    message.flags.forEach { flag -> it.setFlag(flag, true) }
                }
            mirror.saveMessage(copy(), downloadState)
            primary.saveMessage(copy(), downloadState)
            origins?.record(checkNotNull(message.uid))
        } finally {
            Files.deleteIfExists(copyFile)
        }
    }

    override fun getOldestMessageDate(): Date? = primary.getOldestMessageDate()
    override fun getFolderExtraString(name: String): String? = primary.getFolderExtraString(name)

    override fun setFolderExtraString(name: String, value: String?) {
        primary.setFolderExtraString(name, value)
        mirror.setFolderExtraString(name, value)
    }

    override fun getFolderExtraNumber(name: String): Long? = primary.getFolderExtraNumber(name)

    override fun setFolderExtraNumber(name: String, value: Long) {
        primary.setFolderExtraNumber(name, value)
        mirror.setFolderExtraNumber(name, value)
    }
}

/** Records, for every message the mirror writes, which account connection it came through. */
internal class MirrorOrigins(
    private val store: MessageOriginStore,
    private val account: AccountId,
    private val binding: String,
) {
    fun at(folder: String) = FolderOrigins(store, account, binding, folder)
    fun forgetFolders(folders: Collection<String>) = store.forgetFolders(account, folders)
}

internal class FolderOrigins(
    private val store: MessageOriginStore,
    private val account: AccountId,
    private val binding: String,
    private val folder: String,
) {
    fun record(uid: String) = store.record(account, folder, uid, binding)
    fun forget(uids: Collection<String>) = store.forget(account, folder, uids)
    fun forgetAll() = store.forgetAll(account, folder)
}
