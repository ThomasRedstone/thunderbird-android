package com.fsck.k9.mailstore

import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId

/** Bridges the time needed to write user-initiated changes to the store, so the message list updates at once. */
interface SyncMessageListCache {
    fun setFlagForMessages(messageIds: List<Long>, flag: Flag, value: Boolean)

    fun setValueForThreads(threadRootIds: List<Long>, flag: Flag, value: Boolean)

    fun removeFlagForMessages(messageIds: List<Long>, flag: Flag)

    fun removeFlagForThreads(threadRootIds: List<Long>, flag: Flag)

    fun hideMessages(messages: List<SyncLocalMessage>)

    fun unhideMessages(messages: List<SyncLocalMessage>)

    fun isMessageHidden(messageId: Long, folderId: Long): Boolean
}

/** Looks up the [SyncMessageListCache] of an account. */
fun interface SyncMessageListCacheProvider {
    fun getCache(accountId: AccountId): SyncMessageListCache
}
