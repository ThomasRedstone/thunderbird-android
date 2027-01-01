package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import net.thunderbird.app.ubuntutouch.MailFolder
import net.thunderbird.app.ubuntutouch.displayName
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_title_move_to
import net.thunderbird.feature.mail.folder.picker.FolderChoice
import net.thunderbird.feature.mail.folder.picker.ui.ChooseFolderScreen
import net.thunderbird.feature.mail.message.list.ui.component.organism.MessageListSelectionAction
import net.thunderbird.feature.mail.message.list.ui.confirmation.canReportSpam
import org.jetbrains.compose.resources.stringResource

/** What the open folder lets the selection bar and swipes do, and the folders a bulk move can pick. */
internal data class CanonicalFilings(
    val archive: Boolean = false,
    val delete: Boolean = false,
    val spam: Boolean = false,
    val targets: ImmutableList<MailFolder> = persistentListOf(),
    val picking: Boolean = false,
) {
    fun actions(): ImmutableSet<MessageListSelectionAction> = buildSet {
        if (archive) add(MessageListSelectionAction.Archive)
        if (delete) add(MessageListSelectionAction.Delete)
        if (spam) add(MessageListSelectionAction.Spam)
        if (targets.isNotEmpty()) add(MessageListSelectionAction.Move)
    }.toImmutableSet()
}

/** The shared Thunderbird folder picker for a bulk move: only the [targets] that can take a message are listed. */
@Composable
internal fun MoveTargetPicker(
    targets: ImmutableList<MailFolder>,
    onPick: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ChooseFolderScreen(
        modifier = modifier,
        title = stringResource(Res.string.ut_title_move_to),
        folders = targets.map { FolderChoice(it.id, it.displayName, isHidden = it.hidden) }.toImmutableList(),
        onChoose = { onPick(it.id) },
        onCancel = onClose,
    )
}

/**
 * The bulk-filing controls for the mailbox [state]: what its folder allows. A move target must be another folder of
 * the account that can accept a message now: one never synced against this connection is left out.
 */
internal fun LiveMailState.canonicalFilings(): CanonicalFilings {
    val open = folder?.id
    return CanonicalFilings(
        archive = archiveFolder != null && archiveFolder != open,
        delete = trashFolder != null && trashFolder != open,
        spam = canReportSpam(open, spamFolder) && spamFolder !in moveBlocked,
        targets = folders.filter { it.id != open && it.id !in moveBlocked }.toImmutableList(),
        picking = selection.choosingMove,
    )
}
