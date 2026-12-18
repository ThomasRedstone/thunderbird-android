package com.fsck.k9.controller.push

import assertk.assertThat
import assertk.assertions.containsExactly
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.components.core.outcome.Outcome
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.folder.api.data.FolderError
import net.thunderbird.feature.mail.folder.api.data.repository.PushFolderTrackingRepository
import org.junit.Test

class AccountBackendPusherCallbackTest {
    private val accountId = AccountIdFactory.create()
    private val handler = RecordingPushEventHandler()
    private val tracking = RecordingPushFolderTrackingRepository()
    private val callback = AccountBackendPusherCallback(handler, tracking, accountId, TestLogger())

    @Test
    fun `push event synchronizes the folder`() {
        callback.onPushEvent("INBOX")

        assertThat(handler.synced).containsExactly(accountId to "INBOX")
    }

    @Test
    fun `push error is reported for the account`() {
        val error = RuntimeException("boom")

        callback.onPushError(error)

        assertThat(handler.errors).containsExactly(accountId to error)
    }

    @Test
    fun `push not supported disables push tracking`() = runBlocking {
        callback.onPushNotSupported()

        assertThat(tracking.disabled).containsExactly(accountId)
    }
}

private class RecordingPushEventHandler : PushEventHandler {
    val synced = mutableListOf<Pair<AccountId, String>>()
    val errors = mutableListOf<Pair<AccountId, Exception?>>()

    override fun synchronizeMailboxBlocking(accountId: AccountId, folderServerId: String) {
        synced += accountId to folderServerId
    }

    override fun handleException(accountId: AccountId, exception: Exception?) {
        errors += accountId to exception
    }
}

private class RecordingPushFolderTrackingRepository : PushFolderTrackingRepository {
    val disabled = mutableListOf<AccountId>()

    override fun observeEnabled(accountId: AccountId): Flow<Outcome<Boolean, FolderError>> = emptyFlow()

    override suspend fun isEnabled(accountId: AccountId): Outcome<Boolean, FolderError> = Outcome.success(true)

    override suspend fun disable(accountId: AccountId): Outcome<Unit, FolderError> {
        disabled += accountId
        return Outcome.success(Unit)
    }
}
