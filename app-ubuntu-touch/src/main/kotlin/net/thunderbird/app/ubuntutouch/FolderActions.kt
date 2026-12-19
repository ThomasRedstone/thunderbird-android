package net.thunderbird.app.ubuntutouch

import net.thunderbird.app.ubuntutouch.ui.LiveMailEvent
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.message.list.preferences.MessageListPreferences
import net.thunderbird.feature.mail.message.list.ui.confirmation.EmptyFolderKind
import net.thunderbird.feature.mail.message.list.ui.confirmation.emptyFolderKind
import net.thunderbird.feature.mail.message.list.ui.confirmation.needsMarkAllReadConfirmation

/**
 * Thunderbird's folder level actions on the open folder: mark all read, and Empty Trash or Empty Spam. The decisions
 * (which folder offers what) are shared with Thunderbird's list; this file only adapts them to UT's cached mailbox.
 */
internal fun LiveMailState.isOwnFolderList(): Boolean =
    account != null && folder != null && content == null && !searchAllFolders && thread == null && query.isBlank()

/** Mark all read acts on the open folder only, and only while it lists something unread. */
internal fun LiveMailState.canMarkAllRead(): Boolean = isOwnFolderList() && messages.any { it.unread }

/**
 * The "empty" action the open folder offers: Trash or Spam only, never while another folder or a search is shown, and
 * only once this connection has synced the folder (as for a move target) so the server folder is the one on screen.
 */
internal fun LiveMailState.emptyKind(): EmptyFolderKind? {
    val open = folder?.id
    return if (isOwnFolderList() && open != null && open !in moveBlocked) {
        emptyFolderKind(open, trashFolder, spamFolder)
    } else {
        null
    }
}

/** What the folder action bar offers for the open folder. */
internal data class FolderActions(val markAllRead: Boolean = false, val empty: EmptyFolderKind? = null) {
    val any: Boolean get() = markAllRead || empty != null
}

internal fun LiveMailState.folderActions() = FolderActions(canMarkAllRead(), emptyKind())

internal fun LiveMailEvent?.isFolderAction(): Boolean =
    this == LiveMailEvent.MarkAllRead || this == LiveMailEvent.EmptyFolder

/** Queues SEEN for every unread message of exactly [folder] through the flag journal; returns the count. */
internal fun PendingFlagStore.markFolderRead(account: AccountId, folder: String, unread: List<String>): Int {
    unread.chunked(MAX_MAIL_SELECTION).forEach { chunk ->
        enqueueAll(chunk.map { MailMessageKey(account, folder, it) }, Flag.SEEN, true)
    }
    return unread.size
}

internal fun folderActionNotice(event: LiveMailEvent?, count: Int, kind: EmptyFolderKind?): String? = when (event) {
    LiveMailEvent.MarkAllRead ->
        "Marked $count ${if (count == 1) "message" else "messages"} read. Sync to send the change."

    LiveMailEvent.EmptyFolder -> "Emptied ${kind?.name ?: "folder"}."

    else -> null
}

/** Whether [action] asks first: mark all read follows the confirm setting; emptying a folder always asks. */
internal fun FolderActionRequest.needsConfirmation(preferences: MessageListPreferences?): Boolean = when (this) {
    FolderActionRequest.MarkAllRead -> preferences.needsMarkAllReadConfirmation()
    FolderActionRequest.EmptyTrash, FolderActionRequest.EmptySpam -> true
}

internal enum class FolderActionRequest { MarkAllRead, EmptyTrash, EmptySpam }

internal fun FolderActionRequest.event(): LiveMailEvent = when (this) {
    FolderActionRequest.MarkAllRead -> LiveMailEvent.MarkAllRead
    FolderActionRequest.EmptyTrash, FolderActionRequest.EmptySpam -> LiveMailEvent.EmptyFolder
}

internal fun EmptyFolderKind.request() = when (this) {
    EmptyFolderKind.Trash -> FolderActionRequest.EmptyTrash
    EmptyFolderKind.Spam -> FolderActionRequest.EmptySpam
}
