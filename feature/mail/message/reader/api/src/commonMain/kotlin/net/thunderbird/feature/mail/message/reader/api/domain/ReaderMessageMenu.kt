package net.thunderbird.feature.mail.message.reader.api.domain

/** The message view menu actions of Thunderbird's `message_view_option_menu.xml` that the reader offers. */
enum class ReaderMenuAction {
    /** Thunderbird's message header star: adds or removes the star. */
    TOGGLE_STAR,
    DELETE,
    TOGGLE_READ,
    ARCHIVE,
    MOVE,

    /** Thunderbird's "Edit as new message": a copy of the message reopened in the composer. */
    EDIT_AS_NEW,

    /** Thunderbird's "Unsubscribe", from the List-Unsubscribe header. */
    UNSUBSCRIBE,

    /** Thunderbird's "Show headers": the message source. */
    SHOW_HEADERS,

    /** Thunderbird's "Export as EML". */
    EXPORT_EML,
}

/**
 * Which refile actions the message view shows in its bar: the `isMessageViewDeleteActionVisible`,
 * `isMessageViewArchiveActionVisible` and `isMessageViewMoveActionVisible` display settings, with Thunderbird's
 * defaults (only delete is in the bar; archive and move are in the overflow menu).
 */
data class ReaderRefileVisibility(
    val delete: Boolean = true,
    val archive: Boolean = false,
    val move: Boolean = false,
)

/** What the reader shows: [bar] always visible, in Thunderbird's order, and [overflow] behind a "more" control. */
data class ReaderMenu(
    val bar: List<ReaderMenuAction> = emptyList(),
    val overflow: List<ReaderMenuAction> = emptyList(),
) {
    operator fun contains(action: ReaderMenuAction): Boolean = action in bar || action in overflow
}

/**
 * The menu for one message, by the rules of Thunderbird's `MessageViewFragment.prepareMenu`: the star (Thunderbird's
 * header star, which comes before the toolbar) is first in the bar whenever the message [canFlag]; delete is in the
 * bar when its setting says so; mark read/unread is always in the bar; archive and move are in the bar when their
 * setting says so and otherwise in the overflow (Thunderbird's "Move/Archive" submenu), each only when the message
 * [canArchive] or [canMove]. The bar order is star, delete, read/unread, archive, move.
 */
@Suppress("CyclomaticComplexMethod") // One flag per Thunderbird menu entry.
fun readerMenu(
    visibility: ReaderRefileVisibility,
    canDelete: Boolean,
    canArchive: Boolean,
    canMove: Boolean,
    canFlag: Boolean = true,
    canEditAsNew: Boolean = false,
    canUnsubscribe: Boolean = false,
    canShowHeaders: Boolean = false,
    canExport: Boolean = false,
): ReaderMenu {
    val bar = buildList {
        if (canFlag) add(ReaderMenuAction.TOGGLE_STAR)
        if (visibility.delete && canDelete) add(ReaderMenuAction.DELETE)
        add(ReaderMenuAction.TOGGLE_READ)
        if (visibility.archive && canArchive) add(ReaderMenuAction.ARCHIVE)
        if (visibility.move && canMove) add(ReaderMenuAction.MOVE)
    }
    val overflow = buildList {
        if (!visibility.archive && canArchive) add(ReaderMenuAction.ARCHIVE)
        if (!visibility.move && canMove) add(ReaderMenuAction.MOVE)
        // A delete hidden from the bar stays reachable, as the refile menu is Thunderbird's only other route.
        if (!visibility.delete && canDelete) add(0, ReaderMenuAction.DELETE)
        // The rest follow Thunderbird's overflow menu order: edit as new, unsubscribe, show headers, export.
        if (canEditAsNew) add(ReaderMenuAction.EDIT_AS_NEW)
        if (canUnsubscribe) add(ReaderMenuAction.UNSUBSCRIBE)
        if (canShowHeaders) add(ReaderMenuAction.SHOW_HEADERS)
        if (canExport) add(ReaderMenuAction.EXPORT_EML)
    }
    return ReaderMenu(bar, overflow)
}

/** `MessageViewFragment.onDelete`: ask when "confirm delete" is on, or "confirm delete starred" and it is starred. */
fun readerDeleteNeedsConfirmation(confirmDelete: Boolean, confirmDeleteStarred: Boolean, starred: Boolean): Boolean =
    confirmDelete || (confirmDeleteStarred && starred)
