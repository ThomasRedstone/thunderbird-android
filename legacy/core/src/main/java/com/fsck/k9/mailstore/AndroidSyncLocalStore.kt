package com.fsck.k9.mailstore

import app.k9mail.legacy.message.controller.MessageReference
import com.fsck.k9.controller.MessagingControllerCommands.PendingCommand
import com.fsck.k9.mail.FetchProfile
import com.fsck.k9.mail.Part
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderId
import net.thunderbird.feature.mail.message.MessageId

/** Gives the sync engine the [LocalStore] of an account. */
class AndroidSyncLocalStoreProvider(
    private val localStoreProvider: LocalStoreProvider,
) : SyncLocalStoreProvider {
    override fun getInstance(accountId: AccountId): SyncLocalStore {
        return AndroidSyncLocalStore(localStoreProvider.getInstance(accountId))
    }
}

/** Delegates to [LocalStore] unchanged. */
class AndroidSyncLocalStore(private val localStore: LocalStore) : SyncLocalStore {
    override val outboxStateRepository: SyncOutboxStateRepository
        get() = localStore.outboxStateRepository

    override val pendingCommands: List<PendingCommand>
        get() = localStore.pendingCommands

    override fun getFolder(serverId: String?): SyncLocalFolder = AndroidSyncLocalFolder(localStore.getFolder(serverId))

    override fun getFolder(folderId: FolderId): SyncLocalFolder = AndroidSyncLocalFolder(localStore.getFolder(folderId))

    override fun getPersonalNamespaces(forceListAll: Boolean): List<SyncLocalFolder> {
        return localStore.getPersonalNamespaces(forceListAll).map { AndroidSyncLocalFolder(it) }
    }

    override fun addPendingCommand(command: PendingCommand) = localStore.addPendingCommand(command)

    override fun removePendingCommand(command: PendingCommand) = localStore.removePendingCommand(command)

    override fun getMessagesInThread(rootId: Long): List<SyncLocalMessage> = localStore.getMessagesInThread(rootId)

    override fun setFlag(messageIds: List<MessageId>, flag: Flag, newState: Boolean) {
        localStore.setFlag(messageIds, flag, newState)
    }

    override fun setFlagForThreads(threadRootIds: List<Long>, flag: Flag, newState: Boolean) {
        localStore.setFlagForThreads(threadRootIds, flag, newState)
    }

    override fun getFolderIdsAndUids(messageIds: List<MessageId>): Map<FolderId, List<String>> {
        return localStore.getFolderIdsAndUids(messageIds)
    }

    override fun getFolderIdsAndUidsForThreads(threadRootIds: List<Long>): Map<FolderId, List<String>> {
        return localStore.getFolderIdsAndUidsForThreads(threadRootIds)
    }
}

/** Delegates to [LocalFolder] unchanged. Messages are always [LocalMessage]s, so the casts cannot fail. */
@Suppress("TooManyFunctions")
class AndroidSyncLocalFolder(val localFolder: LocalFolder) : SyncLocalFolder {
    override val databaseId: Long get() = localFolder.databaseId
    override val folderId: FolderId get() = localFolder.folderId
    override val serverId: String get() = localFolder.serverId
    override val name: String get() = localFolder.name
    override val accountId: AccountId get() = localFolder.accountId
    override val isLocalOnly: Boolean get() = localFolder.isLocalOnly
    override val isVisible: Boolean get() = localFolder.isVisible
    override val isNotificationsEnabled: Boolean get() = localFolder.isNotificationsEnabled
    override val isSyncEnabled: Boolean get() = localFolder.isSyncEnabled
    override val lastChecked: Long get() = localFolder.lastChecked

    override fun open() = localFolder.open()

    override fun exists(): Boolean = localFolder.exists()

    override fun extractNewMessages(messageServerIds: List<String>): List<String> {
        return localFolder.extractNewMessages(messageServerIds)
    }

    override fun getMessage(uid: String?): SyncLocalMessage? = localFolder.getMessage(uid)

    override fun getMessage(messageId: MessageId): SyncLocalMessage? = localFolder.getMessage(messageId)

    override fun getMessagesByUids(uids: List<String>): List<SyncLocalMessage> = localFolder.getMessagesByUids(uids)

    override fun getMessagesByReference(messageReferences: List<MessageReference>): List<SyncLocalMessage> {
        return localFolder.getMessagesByReference(messageReferences)
    }

    override fun getMessages(includeDeleted: Boolean): List<SyncLocalMessage> = localFolder.getMessages(includeDeleted)

    override fun getMessages(): List<SyncLocalMessage> = localFolder.messages

    override fun getMessageUidById(messageId: MessageId): String? = localFolder.getMessageUidById(messageId)

    override fun fetch(messages: List<SyncLocalMessage>, fetchProfile: FetchProfile) {
        localFolder.fetch(messages.asLocal(), fetchProfile, null)
    }

    override fun changeUid(message: SyncLocalMessage) = localFolder.changeUid(message as LocalMessage)

    override fun destroyMessages(messages: List<SyncLocalMessage>) = localFolder.destroyMessages(messages.asLocal())

    override fun destroyLocalOnlyMessages() = localFolder.destroyLocalOnlyMessages()

    override fun destroyDeletedMessages() = localFolder.destroyDeletedMessages()

    override fun clearAllMessages() = localFolder.clearAllMessages()

    override fun setFlags(messages: List<SyncLocalMessage>, flags: Set<Flag>, value: Boolean) {
        localFolder.setFlags(messages.asLocal(), flags, value)
    }

    override fun setFlags(flags: Set<Flag>, value: Boolean) = localFolder.setFlags(flags, value)

    override fun addPartToMessage(message: SyncLocalMessage, part: Part) {
        localFolder.addPartToMessage(message as LocalMessage, part)
    }

    override fun equals(other: Any?): Boolean = other is AndroidSyncLocalFolder && other.localFolder == localFolder

    override fun hashCode(): Int = localFolder.hashCode()

    @Suppress("UNCHECKED_CAST")
    private fun List<SyncLocalMessage>.asLocal(): List<LocalMessage> = this as List<LocalMessage>
}
