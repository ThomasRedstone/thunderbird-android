package net.thunderbird.app.ubuntutouch

import androidx.compose.runtime.Composable
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_action_copy
import net.thunderbird.app.ubuntutouch.resources.ut_action_move
import net.thunderbird.app.ubuntutouch.resources.ut_title_copy_to
import net.thunderbird.app.ubuntutouch.resources.ut_title_move_to
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.app.ubuntutouch.ui.MailMoveEvent
import net.thunderbird.app.ubuntutouch.ui.MailMoveUiState
import net.thunderbird.app.ubuntutouch.ui.moveRequest
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import org.jetbrains.compose.resources.stringResource

internal fun MailMoveUiState.needsCopyReview(): Boolean {
    val source = overview.source
    val destination = overview.destinations.find { it.folder.id == target }
    return if (kind == MailMoveKind.COPY && source?.generation != null && destination?.generation != null) {
        overview.history.any { it.matchesCompletedCopy(source, destination) }
    } else {
        false
    }
}

internal fun MailMoveUiState.forCopyReview(event: MailMoveEvent): MailMoveUiState? = when (event) {
    MailMoveEvent.ReviewCopyAgain -> if (needsCopyReview()) copy(confirmCopyAgain = true) else this
    MailMoveEvent.KeepCopies -> copy(confirmCopyAgain = false)
    else -> null
}

internal fun MailMoveUiState.operationTitle(): String = when {
    selected != null -> "${selected.kind.title} message"
    role != null -> "${role.title} message"
    request != null -> "${kind.title} message"
    else -> "Message operations"
}

/** Thunderbird's chooser title for the folder being picked: "Move to…" or "Copy to…". */
@Composable
internal fun MailMoveUiState.chooserTitle(): String = stringResource(
    if (kind == MailMoveKind.COPY) Res.string.ut_title_copy_to else Res.string.ut_title_move_to,
)

@Composable
internal fun FilingQueueControls(state: MailMoveUiState, onEvent: (MailMoveEvent) -> Unit) {
    val ready = !state.busy && state.overview.source?.verified == true && state.roleMatchesTarget() &&
        state.overview.destinations.any { it.folder.id == state.target && it.ready }
    CopySourceNotice(state.kind)
    if (state.needsCopyReview()) {
        if (state.confirmCopyAgain) {
            val again = if (state.shared) "Copy again" else "Queue another copy"
            TextBodyLarge("A completed copy is already recorded here. $again only if you want duplicates.")
            ButtonText(again, { onEvent(MailMoveEvent.ConfirmCopyAgain) }, enabled = ready)
            ButtonText("Keep existing copies", { onEvent(MailMoveEvent.KeepCopies) }, enabled = !state.busy)
        } else {
            ButtonText("Review another copy", { onEvent(MailMoveEvent.ReviewCopyAgain) }, enabled = ready)
        }
    } else {
        ButtonText(state.fileLabel(), { onEvent(MailMoveEvent.Queue) }, enabled = ready)
    }
    // Thunderbird files the message at once and sends the command when it can; only the old path has a queue to review.
    if (!state.shared) {
        TextBodyLarge(
            "Queueing saves intent locally. ${state.kind.title} now contacts the server from the review screen.",
        )
    }
}

@Composable
internal fun ReaderCopyAction(state: LiveMailState, onMove: ((MailMoveEvent.Open) -> Unit)?) {
    val key = state.moveRequest() ?: return
    if (onMove == null) return
    ButtonText("Copy message", { onMove(MailMoveEvent.Open(key, kind = MailMoveKind.COPY)) }, enabled = !state.busy)
}

private fun MoveView.matchesCompletedCopy(source: MoveSource, destination: MoveDestination): Boolean =
    sameConnection && move.kind == MailMoveKind.COPY && move.state == MailMoveState.COMPLETE &&
        move.account == source.key.account && move.source == source.key.folder && move.uid == source.key.uid &&
        move.sourceValidity == source.generation && move.target == destination.folder.id &&
        move.targetValidity == destination.generation

@Composable
internal fun CopySourceNotice(kind: MailMoveKind) {
    if (kind == MailMoveKind.COPY) TextBodyLarge("Copy keeps the source message.")
}

/** "Move" and "Copy" as Thunderbird words them on the shared engine; "Queue ..." on the old journal path. */
@Composable
private fun MailMoveUiState.fileLabel(): String = when {
    !shared -> "Queue ${kind.title.lowercase()}"
    kind == MailMoveKind.COPY -> stringResource(Res.string.ut_action_copy)
    else -> stringResource(Res.string.ut_action_move)
}
