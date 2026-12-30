package com.fsck.k9.mailstore

import com.fsck.k9.controller.MessagingControllerCommands.PendingCommand
import net.thunderbird.core.common.exception.MessagingException
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderId
import net.thunderbird.feature.mail.message.MessageId

/**
 * The per-account local store operations the sync engine needs.
 *
 * The Android implementation delegates to `LocalStore` unchanged.
 */
interface SyncLocalStore {
    val outboxStateRepository: SyncOutboxStateRepository

    @get:Throws(MessagingException::class)
    val pendingCommands: List<PendingCommand>

    fun getFolder(serverId: String?): SyncLocalFolder

    fun getFolder(folderId: FolderId): SyncLocalFolder

    @Throws(MessagingException::class)
    fun getPersonalNamespaces(forceListAll: Boolean): List<SyncLocalFolder>

    @Throws(MessagingException::class)
    fun addPendingCommand(command: PendingCommand)

    @Throws(MessagingException::class)
    fun removePendingCommand(command: PendingCommand)

    @Throws(MessagingException::class)
    fun getMessagesInThread(rootId: Long): List<SyncLocalMessage>

    @Throws(MessagingException::class)
    fun setFlag(messageIds: List<MessageId>, flag: Flag, newState: Boolean)

    @Throws(MessagingException::class)
    fun setFlagForThreads(threadRootIds: List<Long>, flag: Flag, newState: Boolean)

    @Throws(MessagingException::class)
    fun getFolderIdsAndUids(messageIds: List<MessageId>): Map<FolderId, List<String>>

    @Throws(MessagingException::class)
    fun getFolderIdsAndUidsForThreads(threadRootIds: List<Long>): Map<FolderId, List<String>>
}

/** Hands out the [SyncLocalStore] for an account. */
interface SyncLocalStoreProvider {
    @Throws(MessagingException::class)
    fun getInstance(accountId: AccountId): SyncLocalStore
}
