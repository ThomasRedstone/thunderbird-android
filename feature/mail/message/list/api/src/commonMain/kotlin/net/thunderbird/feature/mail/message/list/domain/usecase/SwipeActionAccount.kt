package net.thunderbird.feature.mail.message.list.domain.usecase

import net.thunderbird.core.common.action.SwipeAction
import net.thunderbird.core.common.action.SwipeActions
import net.thunderbird.feature.account.AccountId

/** What the swipe actions of one account depend on, without tying callers to a particular account model. */
interface SwipeActionAccount {
    val id: AccountId
    val isPop3: Boolean
    val hasArchiveFolder: Boolean
}

/**
 * Resolves the configured [defaultSwipeAction] for one [account], as Thunderbird does: Archive is unavailable for POP3
 * and, without an archive folder, either offers the archive folder setup or is disabled.
 */
fun resolveSwipeAction(
    account: SwipeActionAccount,
    defaultSwipeAction: SwipeAction,
    shouldShowSetupArchiveFolderDialog: Boolean,
): SwipeAction = when (defaultSwipeAction) {
    SwipeAction.Archive if account.isPop3 -> SwipeAction.ArchiveDisabled

    SwipeAction.Archive if !account.hasArchiveFolder && shouldShowSetupArchiveFolderDialog ->
        SwipeAction.ArchiveSetupArchiveFolder

    SwipeAction.Archive if !account.hasArchiveFolder -> SwipeAction.ArchiveDisabled

    else -> defaultSwipeAction
}

/** The swipe actions of every account in [accounts], derived from the user's [defaults]. */
fun buildSwipeActions(
    defaults: SwipeActions,
    accounts: List<SwipeActionAccount>,
    shouldShowSetupArchiveFolderDialog: Boolean,
): Map<AccountId, SwipeActions> = accounts.associate { account ->
    account.id to SwipeActions(
        leftAction = resolveSwipeAction(account, defaults.leftAction, shouldShowSetupArchiveFolderDialog),
        rightAction = resolveSwipeAction(account, defaults.rightAction, shouldShowSetupArchiveFolderDialog),
    )
}
