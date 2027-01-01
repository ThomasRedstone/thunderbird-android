package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import net.thunderbird.app.ubuntutouch.MailFolderRole
import net.thunderbird.app.ubuntutouch.MailMessageKey
import net.thunderbird.app.ubuntutouch.MailMoveKind
import net.thunderbird.app.ubuntutouch.saveRequest
import net.thunderbird.components.ui.bolt.atom.DropdownMenuBox
import net.thunderbird.components.ui.bolt.atom.button.ButtonIcon
import net.thunderbird.components.ui.bolt.atom.icon.Icons
import net.thunderbird.components.ui.bolt.organism.TopAppBar
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderMenuAction
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderRemoteContentChoice
import net.thunderbird.feature.mail.message.reader.api.ui.MessageReaderPageAction
import net.thunderbird.feature.mail.message.reader.api.ui.MessageReaderPageContent
import net.thunderbird.feature.mail.message.reader.api.ui.pageAction
import net.thunderbird.feature.mail.message.reader.api.ui.readerMenuLabel

/**
 * Thunderbird's message view app bar (`message_view_option_menu.xml`): the up arrow, then the bar actions of
 * [MessageReaderPageContent.menu] as icons (delete and mark read/unread by default; archive and move when their
 * display settings put them there), then the ⋮ menu with [overflow]. The star sits beside the subject, not here.
 */
@Composable
internal fun ReaderTopBar(
    content: MessageReaderPageContent,
    overflow: ImmutableList<ReaderMenuEntry>,
    onAction: (MessageReaderPageAction) -> Unit,
    onBack: () -> Unit,
) {
    TopAppBar(
        title = "",
        navigationIcon = {
            ButtonIcon(
                onClick = onBack,
                imageVector = Icons.Outlined.ArrowBack,
                enabled = !content.busy,
                contentDescription = "Navigate up",
            )
        },
        actions = {
            content.menu.bar.filter { it != ReaderMenuAction.TOGGLE_STAR }.forEach { action ->
                ButtonIcon(
                    onClick = { onAction(action.pageAction()) },
                    imageVector = action.barIcon(content.unread),
                    enabled = !content.busy,
                    contentDescription = readerMenuLabel(action, content),
                )
            }
            if (overflow.isNotEmpty()) ReaderOverflowMenu(overflow)
        },
    )
}

private fun ReaderMenuAction.barIcon(unread: Boolean): ImageVector = when (this) {
    ReaderMenuAction.DELETE -> Icons.Outlined.Delete
    ReaderMenuAction.TOGGLE_READ -> if (unread) Icons.Outlined.MarkEmailRead else Icons.Outlined.MarkEmailUnread
    ReaderMenuAction.ARCHIVE -> Icons.Outlined.Archive
    ReaderMenuAction.MOVE -> Icons.Outlined.DriveFileMove
    else -> Icons.Outlined.MoreVert
}

/** An entry of the reader's ⋮ menu; [enabled] false shows it greyed out while an operation runs. */
internal data class ReaderMenuEntry(val label: String, val enabled: Boolean = true, val onClick: () -> Unit)

/** The app bar's ⋮ menu; an entry that cannot run now (an operation is running) is shown disabled. */
@Composable
internal fun ReaderOverflowMenu(entries: ImmutableList<ReaderMenuEntry>) {
    var expanded by remember { mutableStateOf(false) }
    DropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        options = entries,
        onItemSelected = { entry ->
            expanded = false
            entry.onClick()
        },
        optionToString = { it.label },
        optionEnabled = { it.enabled },
    ) {
        ButtonIcon(
            onClick = { expanded = true },
            imageVector = Icons.Outlined.MoreVert,
            contentDescription = "More options",
        )
    }
}

/** Where the reader's ⋮ menu sends each entry: the host's routes for everything that is not a page action. */
internal class ReaderOverflowRoutes(
    val onAction: (MessageReaderPageAction) -> Unit,
    val onEvent: (LiveMailEvent) -> Unit,
    val onSave: ((MessageSaveEvent) -> Unit)?,
    val onMove: ((MailMoveEvent.Open) -> Unit)?,
    val onCompose: (() -> Unit)?,
    val onPrevious: (() -> Unit)?,
    val onNext: (() -> Unit)?,
)

/**
 * The reader's ⋮ menu in Thunderbird's order: refile (delete when hidden from the bar, archive, move to…), then this
 * port's move panel, copy and folder-role moves; unsubscribe, show headers, export; then the entries Thunderbird has
 * no menu item for (saving, attachments, the formatted view, the source, paging, which Thunderbird does by swiping,
 * and Sync); Compose; and last the mailbox entries of [mailbox]. "Edit as new message" is in the sender row's popup.
 */
@Composable
@Suppress("LongMethod", "CyclomaticComplexMethod") // One line per menu entry, in Thunderbird's order.
internal fun readerOverflow(
    state: LiveMailState,
    content: MessageReaderPageContent,
    remoteImages: ReaderRemoteContentChoice,
    mailbox: ImmutableList<MailMenuEntry>,
    routes: ReaderOverflowRoutes,
): ImmutableList<ReaderMenuEntry> {
    val idle = !state.busy
    val pageEntries = content.menu.overflow.filter { it != ReaderMenuAction.EDIT_AS_NEW }
        .associateWith { action ->
            ReaderMenuEntry(readerMenuLabel(action, content), idle) { routes.onAction(action.pageAction()) }
        }
    val refile = listOf(ReaderMenuAction.DELETE, ReaderMenuAction.ARCHIVE, ReaderMenuAction.MOVE)
    return buildList {
        refile.forEach { action -> pageEntries[action]?.let(::add) }
        val key = state.moveRequest()
        val onMove = routes.onMove
        if (key != null && onMove != null) {
            add(ReaderMenuEntry("Move message", idle) { onMove(MailMoveEvent.Open(key)) })
            add(ReaderMenuEntry("Copy message", idle) { onMove(MailMoveEvent.Open(key, kind = MailMoveKind.COPY)) })
            MailFolderRole.entries.filter { it.isMoveDestination }.forEach { role ->
                add(ReaderMenuEntry("Move to ${role.title}", idle) { onMove(MailMoveEvent.Open(key, role)) })
            }
        }
        pageEntries.filterKeys { it !in refile }.values.forEach(::add)
        val saveRequest = state.saveRequest()
        val onSave = routes.onSave
        if (onSave != null && saveRequest != null) {
            add(ReaderMenuEntry("Save message (.eml)", idle) { onSave(saveRequest) })
            if (state.content?.attachments?.isNotEmpty() == true) {
                val message = MailMessageKey(saveRequest.account, saveRequest.folder, saveRequest.uid)
                add(ReaderMenuEntry("Save attachments", idle) { onSave(MessageSaveEvent.Attachments(message)) })
                add(
                    ReaderMenuEntry("Open attachments", idle) {
                        onSave(MessageSaveEvent.Attachments(message, open = true))
                    },
                )
            }
        }
        if (state.content?.html != null) {
            add(ReaderMenuEntry("Formatted view", idle) { routes.onEvent(LiveMailEvent.ShowFormatted(remoteImages)) })
        }
        add(ReaderMenuEntry("View source", idle) { routes.onEvent(LiveMailEvent.Source()) })
        routes.onPrevious?.let { add(ReaderMenuEntry("Previous message", idle, it)) }
        routes.onNext?.let { add(ReaderMenuEntry("Next message", idle, it)) }
        if (state.account != null) add(ReaderMenuEntry("Sync", idle) { routes.onEvent(LiveMailEvent.Refresh) })
        routes.onCompose?.let { add(ReaderMenuEntry("Compose", onClick = it)) }
        mailbox.forEach { add(ReaderMenuEntry(it.label, onClick = it.onClick)) }
    }.toImmutableList()
}
