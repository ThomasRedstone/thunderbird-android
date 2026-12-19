package net.thunderbird.app.ubuntutouch

/**
 * What a bulk filing does with the selected messages, as in Thunderbird's selection toolbar: delete files them in
 * the account's Trash folder, archive in its Archive folder, spam in its Spam folder, move in a folder the user picks.
 */
internal enum class RefileKind(val role: MailFolderRole?, val title: String) {
    DELETE(MailFolderRole.TRASH, "Deleted"),
    ARCHIVE(MailFolderRole.ARCHIVE, "Archived"),
    SPAM(MailFolderRole.SPAM, "Reported as spam"),
    MOVE(null, "Moved"),
}

/** Outcome of one bulk filing. [skipped] were never queued, [pending] were queued but not yet sent. */
internal data class RefileResult(
    val moved: Int = 0,
    val skipped: Int = 0,
    val pending: Int = 0,
    val unknown: Int = 0,
    /** [pending] are queued with the mail engine, not in the Move journal. */
    val engineQueued: Boolean = false,
) {
    fun notice(kind: RefileKind): String = notice(kind.title)

    /** [title] is the past-tense verb the notice starts with, such as "Moved" or "Copied". */
    fun notice(title: String): String {
        val parts = buildList {
            add("$title $moved ${if (moved == 1) "message" else "messages"}.")
            if (skipped > 0) add("$skipped could not be queued; sync and try again.")
            if (unknown > 0) add("$unknown have an unknown result; review them in Move before retrying.")
            if (pending > 0 && engineQueued) {
                add("$pending are queued and will be sent on the next sync.")
            } else if (pending > 0) {
                add("$pending are still queued in Move.")
            }
        }
        return parts.joinToString(" ")
    }

    override fun toString(): String = "RefileResult(redacted)"
}
