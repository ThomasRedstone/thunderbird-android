package net.thunderbird.feature.mail.message.reader.api.ui

import androidx.compose.runtime.Composable
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderMenuAction
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderSenderActions
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderSenderMenuEntry
import net.thunderbird.feature.mail.message.reader.api.domain.readerSenderActions
import org.jetbrains.compose.resources.stringResource
import tfa.feature.mail.message.reader.api.generated.resources.Res
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_archive
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_delete
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_edit_as_new
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_export_eml
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_mark_read
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_mark_unread
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_move
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_show_headers
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_star
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_unstar
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_unsubscribe

/** The label of a [ReaderMenuAction] for this message, as Thunderbird's menu and app bar show it. */
@Composable
fun readerMenuLabel(action: ReaderMenuAction, content: MessageReaderPageContent): String = stringResource(
    when (action) {
        ReaderMenuAction.TOGGLE_STAR ->
            if (content.starred) Res.string.reader_menu_unstar else Res.string.reader_menu_star

        ReaderMenuAction.DELETE -> Res.string.reader_menu_delete

        ReaderMenuAction.TOGGLE_READ ->
            if (content.unread) Res.string.reader_menu_mark_read else Res.string.reader_menu_mark_unread

        ReaderMenuAction.ARCHIVE -> Res.string.reader_menu_archive

        ReaderMenuAction.MOVE -> Res.string.reader_menu_move

        ReaderMenuAction.EDIT_AS_NEW -> Res.string.reader_menu_edit_as_new

        ReaderMenuAction.UNSUBSCRIBE -> Res.string.reader_menu_unsubscribe

        ReaderMenuAction.SHOW_HEADERS -> Res.string.reader_menu_show_headers

        ReaderMenuAction.EXPORT_EML -> Res.string.reader_menu_export_eml
    },
)

/** The page action a [ReaderMenuAction] asks the host for. */
fun ReaderMenuAction.pageAction(): MessageReaderPageAction = when (this) {
    ReaderMenuAction.TOGGLE_STAR -> MessageReaderPageAction.TOGGLE_STAR
    ReaderMenuAction.DELETE -> MessageReaderPageAction.DELETE
    ReaderMenuAction.TOGGLE_READ -> MessageReaderPageAction.TOGGLE_READ
    ReaderMenuAction.ARCHIVE -> MessageReaderPageAction.ARCHIVE
    ReaderMenuAction.MOVE -> MessageReaderPageAction.MOVE
    ReaderMenuAction.EDIT_AS_NEW -> MessageReaderPageAction.EDIT_AS_NEW
    ReaderMenuAction.UNSUBSCRIBE -> MessageReaderPageAction.UNSUBSCRIBE
    ReaderMenuAction.SHOW_HEADERS -> MessageReaderPageAction.SHOW_HEADERS
    ReaderMenuAction.EXPORT_EML -> MessageReaderPageAction.EXPORT_EML
}

/** The page action an entry of the sender row's popup asks the host for. */
fun ReaderSenderMenuEntry.pageAction(): MessageReaderPageAction = when (this) {
    ReaderSenderMenuEntry.REPLY -> MessageReaderPageAction.REPLY
    ReaderSenderMenuEntry.REPLY_ALL -> MessageReaderPageAction.REPLY_ALL
    ReaderSenderMenuEntry.FORWARD -> MessageReaderPageAction.FORWARD
    ReaderSenderMenuEntry.EDIT_AS_NEW -> MessageReaderPageAction.EDIT_AS_NEW
}

/** The sender row's reply icon and ⋮ popup for this message; "Edit as new message" moved there from the menu. */
fun MessageReaderPageContent.senderActions(): ReaderSenderActions = readerSenderActions(
    replyActions = replyActions,
    canRespond = canRespond,
    canEditAsNew = !busy && ReaderMenuAction.EDIT_AS_NEW in menu,
)
