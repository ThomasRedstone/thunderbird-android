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

/** Outcome of one bulk filing. [skipped] were never queued, [pending] were queued but not submitted. */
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

/**
 * Serves only the previous (UT session) sync path, used when there is no UtSharedSync. On the shared engine, writes
 * go through Thunderbird's MessagingController and its pending commands, and LegacyWriteMigration hands whatever
 * is still journaled here to it once. Removed with that path.
 *
 * Bulk filing through the single-message move journal. Each message gets its own [MailMoveStore] intent record before
 * anything touches the server, so a crash between the journal write and the server operation leaves a QUEUED record
 * (nothing lost, nothing sent twice); a crash after the claim is UNKNOWN on the next start, never replayed.
 * The first message whose outcome is not confirmed stops the run: the rest stay queued for review.
 */
internal class BulkRefile(private val store: MailMoveStore) {

    fun refile(
        keys: List<MailMessageKey>,
        target: String,
        operation: MailOperation,
        transport: MailMoveTransport,
    ): RefileResult {
        require(keys.isNotEmpty() && keys.size <= MAX_MAIL_SELECTION && keys.distinct().size == keys.size)
        require(keys.map { it.account to it.folder }.distinct().size == 1) { "Select messages from one folder" }
        require(keys.first().folder != target)
        val queued = mutableListOf<MailMove>()
        var skipped = 0
        val account = keys.first().account
        for (key in keys) {
            operation.ensureActive()
            try {
                // A message with an earlier move still queued or of unknown result is reviewed in Move, never refiled.
                check(
                    store.list(account).none {
                        it.source == key.folder && it.uid == key.uid && it.state != MailMoveState.COMPLETE
                    },
                )
                queued += store.enqueue(key, target)
            } catch (@Suppress("TooGenericExceptionCaught") _: Exception) {
                skipped++
            }
        }
        val submitting = MailMoveRunner(store, transport)
        var moved = 0
        var unknown = 0
        var stopped = false
        for (move in queued) {
            if (stopped) break
            val outcome = submitting.run(move, operation)
            when (outcome.state) {
                MailMoveState.COMPLETE -> moved++

                MailMoveState.UNKNOWN -> {
                    unknown++
                    stopped = true
                }

                else -> stopped = true
            }
        }
        val pending = queued.count { store.get(it.account, it.id).state == MailMoveState.QUEUED }
        return RefileResult(moved, skipped, pending, unknown)
    }
}
