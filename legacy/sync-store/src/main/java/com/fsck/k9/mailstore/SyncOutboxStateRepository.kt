package com.fsck.k9.mailstore

/** Send-attempt bookkeeping for messages in the outbox. */
interface SyncOutboxStateRepository {
    fun getOutboxState(messageId: Long): OutboxState

    fun initializeOutboxState(messageId: Long)

    fun removeOutboxState(messageId: Long)

    fun incrementSendAttempts(messageId: Long)

    fun decrementSendAttempts(messageId: Long)

    fun setSendAttemptError(messageId: Long, errorMessage: String)

    fun setSendAttemptsExceeded(messageId: Long)
}
