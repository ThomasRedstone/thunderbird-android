package net.thunderbird.app.ubuntutouch

import net.thunderbird.core.common.action.SwipeAction
import net.thunderbird.core.common.action.SwipeActions
import net.thunderbird.core.preference.interaction.INTERACTION_SETTINGS_DEFAULT_SWIPE_ACTION
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.message.list.domain.usecase.SwipeActionAccount
import net.thunderbird.feature.mail.message.list.domain.usecase.buildSwipeActions

/**
 * What the pending-action journal can do for a swipe: flag changes and selecting. Moves, deletes and archiving need
 * the guarded move flow, so Thunderbird's choices for those are turned off rather than offered and dropped.
 */
private val JournalSwipeActions = setOf(
    SwipeAction.None,
    SwipeAction.ToggleSelection,
    SwipeAction.ToggleRead,
    SwipeAction.ToggleStar,
)

/** The cache has no archive folder role the swipe can use and keeps no per-protocol difference. */
private class UtSwipeAccount(override val id: AccountId) : SwipeActionAccount {
    override val isPop3: Boolean = false
    override val hasArchiveFolder: Boolean = false
}

/**
 * The swipe actions for [account]: Thunderbird's [defaults] resolved by the shared account rules, limited to what the
 * journal performs.
 */
internal fun utSwipeActions(
    account: AccountId,
    defaults: SwipeActions = INTERACTION_SETTINGS_DEFAULT_SWIPE_ACTION,
): SwipeActions {
    val resolved = buildSwipeActions(defaults, listOf(UtSwipeAccount(account)), false).getValue(account)
    return SwipeActions(resolved.leftAction.orNone(), resolved.rightAction.orNone())
}

private fun SwipeAction.orNone(): SwipeAction = if (this in JournalSwipeActions) this else SwipeAction.None
