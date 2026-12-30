package com.fsck.k9.mailstore

import net.thunderbird.feature.mail.message.MessageId

/** Send-attempt bookkeeping for messages in the outbox. */
interface SyncOutboxStateRepository {
    fun getOutboxState(messageId: MessageId): OutboxState

    fun initializeOutboxState(messageId: MessageId)

    fun removeOutboxState(messageId: MessageId)

    fun incrementSendAttempts(messageId: MessageId)

    fun decrementSendAttempts(messageId: MessageId)

    fun setSendAttemptError(messageId: MessageId, errorMessage: String)

    fun setSendAttemptsExceeded(messageId: MessageId)
}
