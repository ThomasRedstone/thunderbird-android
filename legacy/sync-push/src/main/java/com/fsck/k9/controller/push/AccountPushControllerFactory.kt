package com.fsck.k9.controller.push

import com.fsck.k9.backend.PushBackendProvider
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.api.data.repository.PushFolderTrackingRepository
import net.thunderbird.feature.mail.folder.api.data.repository.PushFoldersQueryRepository

class AccountPushControllerFactory(
    private val backendManager: PushBackendProvider,
    private val pushEventHandler: PushEventHandler,
    private val pushFolderTrackingRepository: PushFolderTrackingRepository,
    private val pushFoldersQueryRepository: PushFoldersQueryRepository,
    private val logger: Logger,
) {
    fun create(accountId: AccountId): AccountPushController {
        return AccountPushController(
            backendManager,
            pushFoldersQueryRepository,
            backendPusherCallback = AccountBackendPusherCallback(
                pushEventHandler = pushEventHandler,
                pushFolderTrackingRepository = pushFolderTrackingRepository,
                accountId = accountId,
                logger = logger,
            ),
            accountId = accountId,
            logger = logger,
        )
    }
}
