package net.thunderbird.app.ubuntutouch

import net.thunderbird.core.common.action.SwipeAction
import net.thunderbird.core.common.action.SwipeActions
import net.thunderbird.core.preference.interaction.INTERACTION_SETTINGS_DEFAULT_SWIPE_ACTION
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.message.list.domain.usecase.SwipeActionAccount
import net.thunderbird.feature.mail.message.list.domain.usecase.buildSwipeActions

/** Swipe actions that need no folder: flags, selecting, and the filings a host turns on per account. */
private val BaseSwipeActions = setOf(
    SwipeAction.None,
    SwipeAction.ToggleSelection,
    SwipeAction.ToggleRead,
    SwipeAction.ToggleStar,
)

/**
 * What filing the open folder allows: archive needs an archive folder, delete a Trash folder, spam a Spam folder,
 * move another folder.
 */
internal data class UtSwipeFilings(
    val archive: Boolean = false,
    val delete: Boolean = false,
    val spam: Boolean = false,
    val move: Boolean = false,
)

/** Archive is only offered when the account has an archive folder; the cache keeps no per-protocol difference. */
private class UtSwipeAccount(override val id: AccountId, override val hasArchiveFolder: Boolean) :
    SwipeActionAccount {
    override val isPop3: Boolean = false
}

/**
 * The swipe actions for [account]: Thunderbird's [defaults] resolved by the shared account rules, limited to what UT
 * performs: flags, selecting, and the [filings] the open folder allows.
 */
internal fun utSwipeActions(
    account: AccountId,
    defaults: SwipeActions = INTERACTION_SETTINGS_DEFAULT_SWIPE_ACTION,
    filings: UtSwipeFilings = UtSwipeFilings(),
): SwipeActions {
    val resolved = buildSwipeActions(defaults, listOf(UtSwipeAccount(account, filings.archive)), false)
        .getValue(account)
    val allowed = BaseSwipeActions + setOfNotNull(
        SwipeAction.Archive.takeIf { filings.archive },
        SwipeAction.Delete.takeIf { filings.delete },
        SwipeAction.Spam.takeIf { filings.spam },
        SwipeAction.Move.takeIf { filings.move },
    )
    fun SwipeAction.orNone() = if (this in allowed) this else SwipeAction.None
    return SwipeActions(resolved.leftAction.orNone(), resolved.rightAction.orNone())
}
