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

/** The platform host supplies content from its own account-scoped message repository. */
data class MessageReaderPageContent(
    val subject: String,
    val sender: String,
    /** Bare address of the sender, shown under the name when it differs. */
    val senderAddress: String? = null,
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
    TOGGLE_READ,

    /** Delete the message; the host asks first when Thunderbird's confirm-delete settings say so. */
    DELETE,
    ARCHIVE,

    /** The host shows its folder picker and moves the message to the chosen folder. */
    MOVE,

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
            TextBodyLarge("Only a preview is cached.")
            if (onAction != null) {
                ButtonText("Download full message", {
                    onAction(MessageReaderPageAction.DOWNLOAD)
                }, enabled = !content.busy)
            }
        }
        TextTitleLarge(content.subject)
        ReaderHeaderDetails(content)
        ReaderRemoteContentPrompt(content.remoteContent, onAction)
        content.accountName?.let { TextBodyLarge("Account: $it") }
        if (onAction != null) {
            ReaderMenuRows(content, onAction)
            if (!content.plainText) TextBodyLarge("Reply and forward require a cached plain-text body in this preview.")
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
            if (content.menu.overflow.isNotEmpty()) ButtonText("More", { moreShown = !moreShown })
            ButtonText("Message actions", { onAction(MessageReaderPageAction.OPEN_ACTIONS) })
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
private fun ReaderMenuButton(
    action: ReaderMenuAction,
    content: MessageReaderPageContent,
    onAction: (MessageReaderPageAction) -> Unit,
) {
    val label = when (action) {
        ReaderMenuAction.DELETE -> "Delete"
        ReaderMenuAction.TOGGLE_READ -> if (content.unread) "Mark read" else "Mark unread"
        ReaderMenuAction.ARCHIVE -> "Archive"
        ReaderMenuAction.MOVE -> "Move to folder"
    }
    val pageAction = when (action) {
        ReaderMenuAction.DELETE -> MessageReaderPageAction.DELETE
        ReaderMenuAction.TOGGLE_READ -> MessageReaderPageAction.TOGGLE_READ
        ReaderMenuAction.ARCHIVE -> MessageReaderPageAction.ARCHIVE
        ReaderMenuAction.MOVE -> MessageReaderPageAction.MOVE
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
    TextBodyLarge("This message has pictures that load from the internet. Loading them tells the sender you read it.")
    Row {
        ButtonText("Show pictures", { onAction(MessageReaderPageAction.SHOW_REMOTE_IMAGES) })
        ButtonText("Keep blocked", { onAction(MessageReaderPageAction.KEEP_REMOTE_IMAGES_BLOCKED) })
    }
}

@Composable
private fun ReaderAttachments(content: MessageReaderPageContent, onAttachment: ((Int) -> Unit)?) {
    if (!content.complete) {
        TextBodyLarge("Download the complete message to list attachments.")
    } else if (content.attachments.isNotEmpty()) {
        TextBodyLarge("Attachments (${content.attachments.size})")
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
    availableReaderActions(replyActions, canRespond, starred, previousAvailable, nextAvailable, busy)

/** Match the mobile reader's order to the current folder list; never cross a list boundary. */
fun <T> adjacentMessage(messages: List<T>, current: T, offset: Int): T? {
    require(offset == -1 || offset == 1)
    val position = messages.indexOf(current)
    return if (position < 0) null else messages.getOrNull(position + offset)
}
