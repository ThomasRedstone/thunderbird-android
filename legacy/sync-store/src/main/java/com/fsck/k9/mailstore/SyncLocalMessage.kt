package com.fsck.k9.mailstore

import app.k9mail.legacy.message.controller.MessageReference
import com.fsck.k9.mail.internet.MimeMessage
import net.thunderbird.core.common.exception.MessagingException
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.mail.message.MessageId

/**
 * A message in the local store, as the sync engine sees it.
 *
 * This is an abstract class rather than an interface because the engine hands the message to protocol backends as a
 * [com.fsck.k9.mail.Message], and mocks of the Android implementation rely on that being the same object.
 */
abstract class SyncLocalMessage : MimeMessage() {
    abstract val databaseId: Long
    abstract val id: MessageId
    abstract val threadId: Long
    abstract val rootId: Long
    abstract val syncFolder: SyncLocalFolder

    abstract fun makeMessageReference(): MessageReference

    @Throws(MessagingException::class)
    abstract fun setFlagInternal(flag: Flag, set: Boolean)

    @Throws(MessagingException::class)
    abstract fun delete()
}
