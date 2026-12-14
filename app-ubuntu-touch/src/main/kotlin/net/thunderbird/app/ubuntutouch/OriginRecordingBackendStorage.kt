package net.thunderbird.app.ubuntutouch

import com.fsck.k9.backend.api.BackendFolder
import com.fsck.k9.backend.api.BackendFolderUpdater
import com.fsck.k9.backend.api.BackendStorage
import com.fsck.k9.mail.Message
import com.fsck.k9.mail.MessageDownloadState
import net.thunderbird.feature.account.AccountId

/**
 * Thunderbird's store ([store], a `K9BackendStorage`) is the only copy of synced mail. This thin wrapper adds the one
 * thing the store has no place for: which account connection ([binding]) each message was fetched through. Every
 * read and write otherwise goes straight to the store, so nothing here can steer a sync.
 */
internal class OriginRecordingBackendStorage(
    private val store: BackendStorage,
    private val origins: MessageOriginStore,
    private val account: AccountId,
    private val binding: String,
) : BackendStorage by store {
    override fun getFolder(folderServerId: String): BackendFolder =
        OriginRecordingBackendFolder(
            store.getFolder(folderServerId),
            FolderOrigins(origins, account, binding, folderServerId),
        )

    override fun createFolderUpdater(): BackendFolderUpdater = Updater(store.createFolderUpdater())

    private inner class Updater(private val updater: BackendFolderUpdater) : BackendFolderUpdater by updater {
        override fun deleteFolders(folderServerIds: List<String>) {
            updater.deleteFolders(folderServerIds)
            origins.forgetFolders(account, folderServerIds)
        }
    }
}

internal class OriginRecordingBackendFolder(
    private val folder: BackendFolder,
    private val origins: FolderOrigins,
) : BackendFolder by folder {
    override fun destroyMessages(messageServerIds: List<String>) {
        folder.destroyMessages(messageServerIds)
        origins.forget(messageServerIds)
    }

    override fun clearAllMessages() {
        folder.clearAllMessages()
        origins.forgetAll()
    }

    override suspend fun saveMessage(message: Message, downloadState: MessageDownloadState) {
        folder.saveMessage(message, downloadState)
        origins.record(checkNotNull(message.uid))
    }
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
