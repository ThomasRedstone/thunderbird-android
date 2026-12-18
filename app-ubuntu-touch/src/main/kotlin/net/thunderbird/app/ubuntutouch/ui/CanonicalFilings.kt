package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import net.thunderbird.app.ubuntutouch.MailFolder
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.feature.mail.message.list.ui.component.organism.MessageListSelectionAction

/** What the open folder lets the selection bar and swipes do, and the folders a bulk move can pick. */
internal data class CanonicalFilings(
    val archive: Boolean = false,
    val delete: Boolean = false,
    val targets: ImmutableList<MailFolder> = persistentListOf(),
    val picking: Boolean = false,
) {
    fun actions(): ImmutableSet<MessageListSelectionAction> = buildSet {
        if (archive) add(MessageListSelectionAction.Archive)
        if (delete) add(MessageListSelectionAction.Delete)
        if (targets.isNotEmpty()) add(MessageListSelectionAction.Move)
    }.toImmutableSet()
}

/** The folder list for a bulk move: the folders of the open account other than the one being listed. */
@Composable
internal fun MoveTargetPicker(targets: ImmutableList<MailFolder>, onPick: (String) -> Unit, onClose: () -> Unit) {
    Column(Modifier.testTag(MOVE_PICKER_TEST_TAG).verticalScroll(rememberScrollState())) {
        TextBodyLarge("Move to")
        targets.forEach { folder -> ButtonText(folder.name, { onPick(folder.id) }) }
        ButtonText("Cancel", onClose)
    }
}

internal const val MOVE_PICKER_TEST_TAG = "MessageListMovePicker"

/** The bulk-filing controls for the mailbox [state]: what its folder allows. */
internal fun LiveMailState.canonicalFilings(): CanonicalFilings {
    val open = folder?.id
    return CanonicalFilings(
        archive = archiveFolder != null && archiveFolder != open,
        delete = trashFolder != null && trashFolder != open,
        targets = folders.filter { it.id != open }.toImmutableList(),
        picking = selection.choosingMove,
    )
}
