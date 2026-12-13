package app.k9mail.legacy.mailstore

import java.text.Collator
import net.thunderbird.feature.mail.folder.FolderType

/**
 * Thunderbird's folder order for display: Inbox, Outbox, the other special folders, folders in the top group, then
 * the rest by locale-aware name. Android's folder repository and Ubuntu Touch's drawer both use it.
 */
fun <T> displayFolderOrder(
    type: (T) -> FolderType,
    isInTopGroup: (T) -> Boolean,
    name: (T) -> String,
): Comparator<T> =
    compareByDescending<T> { type(it) == FolderType.INBOX }
        .thenByDescending { type(it) == FolderType.OUTBOX }
        .thenByDescending { type(it) != FolderType.REGULAR }
        .thenByDescending { isInTopGroup(it) }
        .thenBy(
            // #10718 use locale-sensitive ordering for folders
            Collator.getInstance().apply {
                decomposition = Collator.CANONICAL_DECOMPOSITION
            },
        ) { name(it) }
