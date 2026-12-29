package com.fsck.k9.mailstore

import app.k9mail.legacy.message.controller.MessageReference
import com.fsck.k9.mail.FetchProfile
import com.fsck.k9.mail.Part
import net.thunderbird.core.common.exception.MessagingException
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderId
import net.thunderbird.feature.mail.message.MessageId

/**
 * The folder operations the sync engine needs from the local store.
 *
 * The Android implementation delegates to `LocalFolder` unchanged.
 */
@Suppress("TooManyFunctions")
interface SyncLocalFolder {
    val databaseId: Long
    val folderId: FolderId
    val serverId: String
    val name: String
    val accountId: AccountId
    val isLocalOnly: Boolean
    val isVisible: Boolean
    val isNotificationsEnabled: Boolean
    val isSyncEnabled: Boolean
    val lastChecked: Long

    @Throws(MessagingException::class)
    fun open()

    @Throws(MessagingException::class)
    fun exists(): Boolean

    @Throws(MessagingException::class)
    fun extractNewMessages(messageServerIds: List<String>): List<String>

    @Throws(MessagingException::class)
    fun getMessage(uid: String?): SyncLocalMessage?

    @Throws(MessagingException::class)
    fun getMessage(messageId: MessageId): SyncLocalMessage?

    @Throws(MessagingException::class)
    fun getMessagesByUids(uids: List<String>): List<SyncLocalMessage>

    @Throws(MessagingException::class)
    fun getMessagesByReference(messageReferences: List<MessageReference>): List<SyncLocalMessage>

    @Throws(MessagingException::class)
    fun getMessages(includeDeleted: Boolean): List<SyncLocalMessage>

    @Throws(MessagingException::class)
    fun getMessages(): List<SyncLocalMessage>

    @Throws(MessagingException::class)
    fun getMessageUidById(messageId: MessageId): String?

    @Throws(MessagingException::class)
    fun fetch(messages: List<SyncLocalMessage>, fetchProfile: FetchProfile)

    @Throws(MessagingException::class)
    fun changeUid(message: SyncLocalMessage)

    @Throws(MessagingException::class)
    fun destroyMessages(messages: List<SyncLocalMessage>)

    @Throws(MessagingException::class)
    fun destroyLocalOnlyMessages()

    @Throws(MessagingException::class)
    fun destroyDeletedMessages()

    @Throws(MessagingException::class)
    fun clearAllMessages()

    @Throws(MessagingException::class)
    fun setFlags(messages: List<SyncLocalMessage>, flags: Set<Flag>, value: Boolean)

    @Throws(MessagingException::class)
    fun setFlags(flags: Set<Flag>, value: Boolean)

    @Throws(MessagingException::class)
    fun addPartToMessage(message: SyncLocalMessage, part: Part)
}
