package com.fsck.k9.controller

import com.fsck.k9.controller.MessagingControllerCommands.PendingAppend
import com.fsck.k9.controller.MessagingControllerCommands.PendingDelete
import com.fsck.k9.controller.MessagingControllerCommands.PendingExpunge
import com.fsck.k9.controller.MessagingControllerCommands.PendingMarkAllAsRead
import com.fsck.k9.controller.MessagingControllerCommands.PendingMoveAndMarkAsRead
import com.fsck.k9.controller.MessagingControllerCommands.PendingMoveOrCopy
import com.fsck.k9.controller.MessagingControllerCommands.PendingReplace
import com.fsck.k9.controller.MessagingControllerCommands.PendingSetFlag
import net.thunderbird.core.common.exception.MessagingException
import net.thunderbird.feature.account.AccountId

/**
 * What a pending command needs from the sync engine to run itself.
 *
 * Implemented by `MessagingController`; kept here so the command types don't depend on it.
 */
interface PendingCommandProcessor {
    @Throws(MessagingException::class)
    fun processPendingAppend(command: PendingAppend, accountId: AccountId)

    @Throws(MessagingException::class)
    fun processPendingReplace(pendingReplace: PendingReplace, accountId: AccountId)

    @Throws(MessagingException::class)
    fun processPendingMoveOrCopy(command: PendingMoveOrCopy, accountId: AccountId)

    @Throws(MessagingException::class)
    fun processPendingMoveAndRead(command: PendingMoveAndMarkAsRead, accountId: AccountId)

    @Throws(MessagingException::class)
    fun processPendingSetFlag(command: PendingSetFlag, accountId: AccountId)

    @Throws(MessagingException::class)
    fun processPendingDelete(command: PendingDelete, accountId: AccountId)

    @Throws(MessagingException::class)
    fun processPendingExpunge(command: PendingExpunge, accountId: AccountId)

    @Throws(MessagingException::class)
    fun processPendingMarkAllAsRead(command: PendingMarkAllAsRead, accountId: AccountId)

    @Throws(MessagingException::class)
    fun processPendingEmptySpam(accountId: AccountId)

    @Throws(MessagingException::class)
    fun processPendingEmptyTrash(accountId: AccountId)
}
