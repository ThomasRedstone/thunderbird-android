package com.fsck.k9.mailstore

import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderId
import net.thunderbird.feature.mail.message.MessageId

/** Gives the sync engine the per-account [MessageListCache]. */
class AndroidSyncMessageListCacheProvider : SyncMessageListCacheProvider {
    override fun getCache(accountId: AccountId): SyncMessageListCache {
        return AndroidSyncMessageListCache(MessageListCache.getCache(accountId))
    }
}

/** Delegates to [MessageListCache] unchanged. Messages are always [LocalMessage]s, so the casts cannot fail. */
class AndroidSyncMessageListCache(private val cache: MessageListCache) : SyncMessageListCache {
    override fun setFlagForMessages(messageIds: List<MessageId>, flag: Flag, value: Boolean) {
        cache.setFlagForMessages(messageIds, flag, value)
    }

    override fun setValueForThreads(threadRootIds: List<Long>, flag: Flag, value: Boolean) {
        cache.setValueForThreads(threadRootIds, flag, value)
    }

    override fun removeFlagForMessages(messageIds: List<MessageId>, flag: Flag) {
        cache.removeFlagForMessages(messageIds, flag)
    }

    override fun removeFlagForThreads(threadRootIds: List<Long>, flag: Flag) {
        cache.removeFlagForThreads(threadRootIds, flag)
    }

    override fun hideMessages(messages: List<SyncLocalMessage>) {
        cache.hideMessages(messages.map { it as LocalMessage })
    }

    override fun unhideMessages(messages: List<SyncLocalMessage>) {
        cache.unhideMessages(messages.map { it as LocalMessage })
    }

    override fun isMessageHidden(messageId: MessageId, folderId: FolderId): Boolean {
        return cache.isMessageHidden(messageId, folderId)
    }
}
