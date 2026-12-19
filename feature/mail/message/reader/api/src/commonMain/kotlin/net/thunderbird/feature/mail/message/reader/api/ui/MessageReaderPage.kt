package net.thunderbird.feature.mail.message.reader.api.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.atom.text.TextTitleLarge
import net.thunderbird.feature.mail.message.reader.api.domain.MessageReaderAction
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderCryptoStatus
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderHeaderState
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderMenu
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderMenuAction
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderRecipientGroup
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderRemoteContent
import net.thunderbird.feature.mail.message.reader.api.domain.ReplyActions
import net.thunderbird.feature.mail.message.reader.api.domain.availableReaderActions
import net.thunderbird.feature.mail.message.reader.api.domain.contactLetter
import net.thunderbird.feature.mail.message.reader.api.ui.attachment.AttachmentUiItem
import net.thunderbird.feature.mail.message.reader.api.ui.component.organism.AttachmentCardContent
import org.jetbrains.compose.resources.stringResource
import tfa.feature.mail.message.reader.api.generated.resources.Res
import tfa.feature.mail.message.reader.api.generated.resources.reader_account_label
import tfa.feature.mail.message.reader.api.generated.resources.reader_attachments_count
import tfa.feature.mail.message.reader.api.generated.resources.reader_download_full_message
import tfa.feature.mail.message.reader.api.generated.resources.reader_download_to_list_attachments
import tfa.feature.mail.message.reader.api.generated.resources.reader_keep_blocked
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_archive
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_delete
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_edit_as_new
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_export_eml
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_mark_read
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_mark_unread
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_message_actions
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_more
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_move
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_show_headers
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_star
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_unstar
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_unsubscribe
import tfa.feature.mail.message.reader.api.generated.resources.reader_plain_text_required
import tfa.feature.mail.message.reader.api.generated.resources.reader_preview_only
import tfa.feature.mail.message.reader.api.generated.resources.reader_remote_images_prompt
import tfa.feature.mail.message.reader.api.generated.resources.reader_show_pictures

/** The platform host supplies content from its own account-scoped message repository. */
data class MessageReaderPageContent(
    val subject: String,
    val sender: String,
    /** Bare address of the sender, shown under the name when it differs. */
    val senderAddress: String? = null,
    /** URL of the sender's contact picture (Thunderbird's "show contact pictures"); null when there is none. */
    val senderPhotoUrl: String? = null,
    val body: String,
    val accountName: String? = null,
    /** Collapsed recipient line such as "me, Alice, +2"; null when the host has no recipients to show. */
    val recipients: String? = null,
    /** Every recipient by header, for the expanded view; empty when the host has none. */
    val recipientGroups: List<ReaderRecipientGroup> = emptyList(),
    /** Localized, already formatted sent date. */
    val date: String? = null,
    val complete: Boolean = true,
    val plainText: Boolean = true,
    val unread: Boolean = false,
    val starred: Boolean = false,
    val previousAvailable: Boolean = false,
    val nextAvailable: Boolean = false,
    val busy: Boolean = false,
    val attachments: List<AttachmentUiItem<*>> = emptyList(),
    /** Which reply actions Thunderbird's rules offer; null when the host has not worked it out, which offers both. */
    val replyActions: ReplyActions? = null,
    /** Encryption/signature chip; DISABLED (the default) hides it. */
    val cryptoStatus: ReaderCryptoStatus = ReaderCryptoStatus.DISABLED,
    /** Remote pictures in the formatted body and what the reader chose about them. */
    val remoteContent: ReaderRemoteContent = ReaderRemoteContent(),
    /** Thunderbird's "fixed-width font" message view setting: the plain-text body is drawn in a monospace font. */
    val fixedWidthFont: Boolean = false,
    /** The refile and read actions to offer; the default is the read toggle alone, as before the menu existed. */
    val menu: ReaderMenu = ReaderMenu(bar = listOf(ReaderMenuAction.TOGGLE_READ)),
) {
    override fun toString(): String = "MessageReaderPageContent(redacted)"
}

enum class MessageReaderPageAction {
    DOWNLOAD,

    /** Add or remove the star (Thunderbird's header star). */
    TOGGLE_STAR,

    /** Mark read or unread; marking unread returns to the list, as Thunderbird's default setting does. */
    TOGGLE_READ,

    /** Delete the message; the host asks first when Thunderbird's confirm-delete settings say so. */
    DELETE,
    ARCHIVE,

    /** The host shows its folder picker and moves the message to the chosen folder. */
    MOVE,

    /** The host reopens the message in the composer as a new message. */
    EDIT_AS_NEW,

    /** The host starts the message's List-Unsubscribe route; it never requests a URL itself. */
    UNSUBSCRIBE,

    /** The host shows the message headers. */
    SHOW_HEADERS,

    /** The host saves the message as an .eml file. */
    EXPORT_EML,

    /** The host shows its action sheet: [MessageReaderPageContent.readerActions] says what to offer. */
    OPEN_ACTIONS,

    /** The reader allowed remote pictures for this message. */
    SHOW_REMOTE_IMAGES,

    /** The reader chose to keep remote pictures blocked. */
    KEEP_REMOTE_IMAGES_BLOCKED,
}

/** Reader content shared by mobile hosts; actions and message loading stay with the host. */
@Composable
fun MessageReaderPage(
    content: MessageReaderPageContent,
    modifier: Modifier = Modifier,
    onAction: ((MessageReaderPageAction) -> Unit)? = null,
    onAttachment: ((Int) -> Unit)? = null,
) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
        if (!content.complete) {
            TextBodyLarge(stringResource(Res.string.reader_preview_only))
            if (onAction != null) {
                ButtonText(stringResource(Res.string.reader_download_full_message), {
                    onAction(MessageReaderPageAction.DOWNLOAD)
                }, enabled = !content.busy)
            }
        }
        TextTitleLarge(content.subject)
        ReaderHeaderDetails(content)
        ReaderRemoteContentPrompt(content.remoteContent, onAction)
        content.accountName?.let { TextBodyLarge(stringResource(Res.string.reader_account_label, it)) }
        if (onAction != null) {
            ReaderMenuRows(content, onAction)
            if (!content.plainText) TextBodyLarge(stringResource(Res.string.reader_plain_text_required))
        }
        SelectionContainer { ReaderPlainBody(content) }
        ReaderAttachments(content, onAttachment)
    }
}

@Composable
private fun ReaderPlainBody(content: MessageReaderPageContent) {
    if (content.fixedWidthFont) {
        TextBodyLarge(
            buildAnnotatedString {
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(content.body) }
            },
        )
    } else {
        TextBodyLarge(content.body)
    }
}

@Composable
private fun ReaderMenuRows(content: MessageReaderPageContent, onAction: (MessageReaderPageAction) -> Unit) {
    var moreShown by remember(content.subject) { mutableStateOf(false) }
    Column {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            content.menu.bar.forEach { ReaderMenuButton(it, content, onAction) }
            if (content.menu.overflow.isNotEmpty()) {
                ButtonText(stringResource(Res.string.reader_menu_more), {
                    moreShown =
                        !moreShown
                })
            }
            if (content.readerActions().isNotEmpty()) {
                ButtonText(stringResource(Res.string.reader_menu_message_actions), {
                    onAction(MessageReaderPageAction.OPEN_ACTIONS)
                })
            }
        }
        if (moreShown && content.menu.overflow.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                content.menu.overflow.forEach {
                    ReaderMenuButton(it, content) { action ->
                        moreShown = false
                        onAction(action)
                    }
                }
            }
        }
    }
}

@Composable
@Suppress("CyclomaticComplexMethod") // One label and one page action per menu entry.
private fun ReaderMenuButton(
    action: ReaderMenuAction,
    content: MessageReaderPageContent,
    onAction: (MessageReaderPageAction) -> Unit,
) {
    val label = when (action) {
        ReaderMenuAction.TOGGLE_STAR -> stringResource(
            if (content.starred) Res.string.reader_menu_unstar else Res.string.reader_menu_star,
        )

        ReaderMenuAction.DELETE -> stringResource(Res.string.reader_menu_delete)

        ReaderMenuAction.TOGGLE_READ -> stringResource(
            if (content.unread) Res.string.reader_menu_mark_read else Res.string.reader_menu_mark_unread,
        )

        ReaderMenuAction.ARCHIVE -> stringResource(Res.string.reader_menu_archive)

        ReaderMenuAction.MOVE -> stringResource(Res.string.reader_menu_move)

        ReaderMenuAction.EDIT_AS_NEW -> stringResource(Res.string.reader_menu_edit_as_new)

        ReaderMenuAction.UNSUBSCRIBE -> stringResource(Res.string.reader_menu_unsubscribe)

        ReaderMenuAction.SHOW_HEADERS -> stringResource(Res.string.reader_menu_show_headers)

        ReaderMenuAction.EXPORT_EML -> stringResource(Res.string.reader_menu_export_eml)
    }
    val pageAction = when (action) {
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
    ButtonText(label, { onAction(pageAction) }, enabled = !content.busy)
}

@Composable
private fun ReaderHeaderDetails(content: MessageReaderPageContent) {
    var expanded by remember(content.sender, content.subject) { mutableStateOf(false) }
    val header = content.headerState(expanded)
    ReaderMessageHeader(header, { expanded = header.toggled().expanded })
}

/** The shared header state for this content; [expanded] is the host's view state. */
fun MessageReaderPageContent.headerState(expanded: Boolean = false): ReaderHeaderState = ReaderHeaderState(
    senderName = sender,
    senderAddress = senderAddress,
    avatarLetter = contactLetter(sender.takeIf { it != senderAddress }, senderAddress ?: sender),
    avatarUrl = senderPhotoUrl,
    date = date,
    starred = starred,
    recipientSummary = recipients,
    recipientGroups = recipientGroups,
    expanded = expanded,
    cryptoStatus = cryptoStatus,
)

@Composable
private fun ReaderRemoteContentPrompt(
    remoteContent: ReaderRemoteContent,
    onAction: ((MessageReaderPageAction) -> Unit)?,
) {
    if (!remoteContent.showPrompt || onAction == null) return
    TextBodyLarge(stringResource(Res.string.reader_remote_images_prompt))
    Row {
        ButtonText(stringResource(Res.string.reader_show_pictures), {
            onAction(MessageReaderPageAction.SHOW_REMOTE_IMAGES)
        })
        ButtonText(stringResource(Res.string.reader_keep_blocked), {
            onAction(MessageReaderPageAction.KEEP_REMOTE_IMAGES_BLOCKED)
        })
    }
}

@Composable
private fun ReaderAttachments(content: MessageReaderPageContent, onAttachment: ((Int) -> Unit)?) {
    if (!content.complete) {
        TextBodyLarge(stringResource(Res.string.reader_download_to_list_attachments))
    } else if (content.attachments.isNotEmpty()) {
        TextBodyLarge(stringResource(Res.string.reader_attachments_count, content.attachments.size))
        content.attachments.forEachIndexed { index, attachment ->
            val save = { if (!content.busy) onAttachment?.invoke(index) }
            AttachmentCardContent(attachment = attachment, onClick = save, onDownloadClick = save)
        }
    }
}

private val MessageReaderPageContent.canRespond: Boolean
    get() = !busy && complete && plainText

/** What the action sheet offers for this message, by Thunderbird's reply rules. */
fun MessageReaderPageContent.readerActions(): Set<MessageReaderAction> =
    availableReaderActions(replyActions, canRespond, previousAvailable, nextAvailable, busy)

/** Match the mobile reader's order to the current folder list; never cross a list boundary. */
fun <T> adjacentMessage(messages: List<T>, current: T, offset: Int): T? {
    require(offset == -1 || offset == 1)
    val position = messages.indexOf(current)
    return if (position < 0) null else messages.getOrNull(position + offset)
}
