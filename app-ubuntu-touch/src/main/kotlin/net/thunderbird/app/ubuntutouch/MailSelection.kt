package net.thunderbird.app.ubuntutouch

import net.thunderbird.app.ubuntutouch.ui.LiveMailEvent
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId

internal const val MAX_MAIL_SELECTION = 1000

internal data class MailMessageKey(val account: AccountId, val folder: String, val uid: String) {
    override fun toString(): String = "MailMessageKey(redacted)"
}

internal data class MailSelection(
    val active: Boolean = false,
    val keys: Set<MailMessageKey> = emptySet(),
    /** The folder picker for a bulk move is open. */
    val choosingMove: Boolean = false,
) {
    override fun toString(): String = "MailSelection(redacted)"
}

internal sealed interface MailSelectionAction {
    data object Start : MailSelectionAction
    data object Clear : MailSelectionAction
    data object All : MailSelectionAction
    data class Toggle(val key: MailMessageKey) : MailSelectionAction
    data class ApplyFlag(val flag: Flag, val enabled: Boolean) : MailSelectionAction

    /** Delete and archive file the selection in the account's Trash/Archive; move needs a [target] folder. */
    data class Refile(val kind: RefileKind, val target: String? = null) : MailSelectionAction

    /** Opens or closes the folder picker for a bulk move. */
    data class ChooseMove(val open: Boolean) : MailSelectionAction
}

internal fun LiveMailState.listedMessageKeys(): List<MailMessageKey> = if (searchAllFolders) {
    searchHits.map { MailMessageKey(it.account, it.folder.id, it.message.id) }
} else {
    val owner = account
    val source = folder
    if (owner == null || source == null) emptyList() else messages.map { MailMessageKey(owner, source.id, it.id) }
}

internal fun LiveMailState.updateSelection(action: MailSelectionAction): LiveMailState {
    val listed = listedMessageKeys().toSet()
    val keys = selection.keys.intersect(listed)
    val changed = when (action) {
        MailSelectionAction.Start -> MailSelection(active = true)

        MailSelectionAction.Clear -> MailSelection()

        MailSelectionAction.All -> MailSelection(true, listed.take(MAX_MAIL_SELECTION).toSet())

        is MailSelectionAction.Toggle -> {
            require(selection.active && action.key in listed)
            if (action.key in keys) {
                MailSelection(true, keys - action.key)
            } else {
                MailSelection(true, (keys + action.key).take(MAX_MAIL_SELECTION).toSet())
            }
        }

        is MailSelectionAction.ApplyFlag, is MailSelectionAction.Refile -> selection

        is MailSelectionAction.ChooseMove ->
            if (selection.active && keys.isNotEmpty()) MailSelection(true, keys, action.open) else selection
    }
    return copy(
        selection = changed,
        notice = if (listed.size > MAX_MAIL_SELECTION) {
            "Select up to $MAX_MAIL_SELECTION listed messages at a time."
        } else {
            null
        },
    )
}

internal fun LiveMailState.retainListedSelection(): LiveMailState = copy(
    selection = selection.copy(keys = selection.keys.intersect(listedMessageKeys().toSet())),
)

internal fun LiveMailState.forMailEvent(event: LiveMailEvent): LiveMailState =
    if (event is LiveMailEvent.Selection) this else copy(selection = MailSelection())

internal fun handleLocalMailAction(
    event: LiveMailEvent,
    current: LiveMailState,
    publish: (LiveMailState) -> Unit,
    apply: () -> Unit,
): Boolean {
    return when {
        handleSourceEvent(event, current, publish, apply) -> true

        event == LiveMailEvent.SyncQueuedFlags -> {
            apply()
            true
        }

        event == LiveMailEvent.MarkAllRead -> {
            if (current.canMarkAllRead()) apply()
            true
        }

        event == LiveMailEvent.EmptyFolder -> {
            if (current.emptyKind() != null) apply()
            true
        }

        event is LiveMailEvent.Selection -> {
            handleSelectionAction(event.action, current, publish, apply)
            true
        }

        event is LiveMailEvent.OpenThread -> {
            require(current.content == null && !current.searchAllFolders && current.folder != null)
            require(current.messages.any { it.threadRoot == event.root })
            publish(current.copy(thread = event.root, notice = null))
            true
        }

        else -> false
    }
}

private fun handleSelectionAction(
    action: MailSelectionAction,
    current: LiveMailState,
    publish: (LiveMailState) -> Unit,
    apply: () -> Unit,
) {
    if (current.folder != null && current.content == null) {
        if (action is MailSelectionAction.Refile) {
            if (current.canRefile(action)) apply()
        } else if (action is MailSelectionAction.ApplyFlag) {
            require(action.flag in setOf(Flag.SEEN, Flag.FLAGGED))
            val keys = current.selection.keys
            if (current.selection.active && keys.isNotEmpty() && current.listedMessageKeys().containsAll(keys)) apply()
        } else {
            publish(current.updateSelection(action))
        }
    }
}

internal fun LiveMailState.isMessageList(): Boolean = folder != null && content == null

internal fun LiveMailState.canDiscardAccountChanges(): Boolean =
    confirmDiscard && !searchScope.spansAccounts

/** The target folder for [action]: Trash, Archive or the picked folder, or null when it cannot be filed. */
internal fun LiveMailState.refileTarget(action: MailSelectionAction.Refile): String? = when (action.kind) {
    RefileKind.DELETE -> trashFolder

    RefileKind.ARCHIVE -> archiveFolder

    // Only a Spam folder this connection has synced can take a message, as in the folder picker.
    RefileKind.SPAM -> spamFolder?.takeIf { it !in moveBlocked }

    RefileKind.MOVE -> action.target?.takeIf { target ->
        folders.any { it.id == target } && target !in moveBlocked
    }
}

/**
 * Filing the open message needs a reader opened from a listed folder, and a target that is not the folder it is in.
 * It is the single-message form of [canRefile]: the target rules are the same.
 */
internal fun LiveMailState.canRefileOpen(event: LiveMailEvent.RefileOpen): Boolean {
    val opened = content ?: return false
    val target = refileTarget(MailSelectionAction.Refile(event.kind, event.target))
    return source == null && folder != null && opened.summary.id.isNotEmpty() && target != null && target != folder.id
}

/** A bulk filing needs a selection of listed messages from one folder and a different target folder. */
internal fun LiveMailState.canRefile(action: MailSelectionAction.Refile): Boolean {
    val keys = selection.keys
    val target = refileTarget(action)
    return selection.active && keys.isNotEmpty() && !searchAllFolders &&
        listedMessageKeys().containsAll(keys) &&
        keys.map { it.account to it.folder }.distinct().size == 1 &&
        target != null && target != keys.first().folder
}
