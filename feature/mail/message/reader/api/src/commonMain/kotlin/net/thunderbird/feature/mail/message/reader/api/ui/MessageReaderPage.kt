package net.thunderbird.feature.mail.message.reader.api.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.thunderbird.components.ui.bolt.atom.button.ButtonIcon
import net.thunderbird.components.ui.bolt.atom.button.ButtonIconDefaults
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.icon.Icons
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.atom.text.TextLabelMedium
import net.thunderbird.components.ui.bolt.atom.text.TextTitleLarge
import net.thunderbird.components.ui.bolt.theme.BoltTheme
import net.thunderbird.feature.mail.message.reader.api.domain.MessageReaderAction
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderCryptoStatus
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderHeaderState
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderMenu
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderMenuAction
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderRecipientGroup
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderRemoteContent
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderSenderActions
import net.thunderbird.feature.mail.message.reader.api.domain.ReplyActions
import net.thunderbird.feature.mail.message.reader.api.domain.availableReaderActions
import net.thunderbird.feature.mail.message.reader.api.domain.contactLetter
import net.thunderbird.feature.mail.message.reader.api.ui.attachment.AttachmentUiItem
import net.thunderbird.feature.mail.message.reader.api.ui.component.organism.AttachmentCardContent
import org.jetbrains.compose.resources.stringResource
import tfa.feature.mail.message.reader.api.generated.resources.Res
import tfa.feature.mail.message.reader.api.generated.resources.reader_attachments_count
import tfa.feature.mail.message.reader.api.generated.resources.reader_download_full_message
import tfa.feature.mail.message.reader.api.generated.resources.reader_download_to_list_attachments
import tfa.feature.mail.message.reader.api.generated.resources.reader_keep_blocked
import tfa.feature.mail.message.reader.api.generated.resources.reader_plain_text_required
import tfa.feature.mail.message.reader.api.generated.resources.reader_preview_only
import tfa.feature.mail.message.reader.api.generated.resources.reader_remote_images_prompt
import tfa.feature.mail.message.reader.api.generated.resources.reader_show_pictures

/** The platform host supplies content from its own account-scoped message repository. */
data class MessageReaderPageContent(
    val subject: String,
    val sender: String,
    /** Bare address of the sender, shown in the header details when it differs from the name. */
    val senderAddress: String? = null,
    /** URL of the sender's contact picture (Thunderbird's "show contact pictures"); null when there is none. */
    val senderPhotoUrl: String? = null,
    val body: String,
    /**
     * The account chip above the subject. Thunderbird shows it only where messages of several accounts can appear
     * (the unified inbox, or more than one account), so a host sets it only then.
     */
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

    /** The host opens the composer with a reply to the sender (the header's reply icon or its popup). */
    REPLY,

    /** The host opens the composer with a reply to everyone. */
    REPLY_ALL,

    /** The host opens the composer with the message forwarded. */
    FORWARD,

    /** The reader allowed remote pictures for this message. */
    SHOW_REMOTE_IMAGES,

    /** The reader chose to keep remote pictures blocked. */
    KEEP_REMOTE_IMAGES_BLOCKED,
}

/** Thunderbird's `message_view_header.xml` margins. */
private val PAGE_MARGIN = 16.dp

/** Thunderbird's star colour, as the message list's star uses. */
@Suppress("MagicNumber")
private val STAR_COLOR = Color(0xFFF4C430)

/**
 * Reader content shared by mobile hosts, laid out as Thunderbird's message view below its app bar: the account chip
 * (when the host sets one), the subject with the star beside it, the sender row ([ReaderMessageHeader]) and the body.
 * The app bar (back, delete, read toggle and the menu) belongs to the host; [readerMenuLabel] and [pageAction] give
 * it the entries of [MessageReaderPageContent.menu]. Actions and message loading stay with the host.
 */
@Composable
fun MessageReaderPage(
    content: MessageReaderPageContent,
    modifier: Modifier = Modifier,
    onAction: ((MessageReaderPageAction) -> Unit)? = null,
    onAttachment: ((Int) -> Unit)? = null,
) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        content.accountName?.let { ReaderAccountChip(it) }
        ReaderSubjectRow(content, onAction, topMargin = if (content.accountName == null) PAGE_MARGIN else 8.dp)
        ReaderHeaderDetails(content, onAction)
        Column(Modifier.fillMaxWidth().padding(horizontal = PAGE_MARGIN), Arrangement.spacedBy(12.dp)) {
            if (!content.complete) {
                TextBodyLarge(stringResource(Res.string.reader_preview_only))
                if (onAction != null) {
                    ButtonText(stringResource(Res.string.reader_download_full_message), {
                        onAction(MessageReaderPageAction.DOWNLOAD)
                    }, enabled = !content.busy)
                }
            }
            ReaderRemoteContentPrompt(content.remoteContent, onAction)
            if (onAction != null && !content.plainText) {
                TextBodyLarge(stringResource(Res.string.reader_plain_text_required))
            }
            SelectionContainer { ReaderPlainBody(content) }
            ReaderAttachments(content, onAttachment)
        }
    }
}

@Composable
private fun ReaderAccountChip(name: String) {
    Box(
        Modifier.padding(start = PAGE_MARGIN, top = PAGE_MARGIN)
            .clip(RoundedCornerShape(8.dp))
            .background(BoltTheme.colors.secondaryContainer)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        TextLabelMedium(name, color = BoltTheme.colors.onSecondaryContainer, maxLines = 1)
    }
}

/** Thunderbird's subject line: Title Large, up to three lines, with the header star at its end. */
@Composable
private fun ReaderSubjectRow(
    content: MessageReaderPageContent,
    onAction: ((MessageReaderPageAction) -> Unit)?,
    topMargin: Dp,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextTitleLarge(
            content.subject,
            Modifier.weight(1f).padding(start = PAGE_MARGIN, top = topMargin, end = 8.dp, bottom = PAGE_MARGIN),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        val canStar = onAction != null && ReaderMenuAction.TOGGLE_STAR in content.menu
        if (canStar || content.starred) {
            ButtonIcon(
                onClick = { onAction?.invoke(MessageReaderPageAction.TOGGLE_STAR) },
                imageVector = if (content.starred) Icons.Filled.Star else Icons.Outlined.Star,
                modifier = Modifier.padding(bottom = 8.dp),
                enabled = canStar && !content.busy,
                contentDescription = readerMenuLabel(ReaderMenuAction.TOGGLE_STAR, content),
                colors = ButtonIconDefaults.buttonIconColors(
                    contentColor = if (content.starred) STAR_COLOR else BoltTheme.colors.onSurface,
                ),
            )
        }
    }
}

@Composable
private fun ReaderPlainBody(content: MessageReaderPageContent) {
    val style = readerPlainBodyStyle(BoltTheme.typography.bodyLarge).copy(color = BoltTheme.colors.onSurface)
    if (content.fixedWidthFont) {
        BasicText(
            buildAnnotatedString {
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(content.body) }
            },
            style = style,
        )
    } else {
        BasicText(content.body, style = style)
    }
}

/**
 * The plain-text body as Android's reader draws it: in its WebView, at the 16px default font size
 * (`textZoom` 100%), with normal tracking and `line-height: normal`, which is the font's own line spacing.
 * Only size, tracking and line height change; the rest of [base] is kept.
 */
internal fun readerPlainBodyStyle(base: TextStyle): TextStyle = base.copy(
    fontSize = READER_PLAIN_BODY_FONT_SIZE,
    letterSpacing = 0.sp,
    lineHeight = TextUnit.Unspecified,
)

private val READER_PLAIN_BODY_FONT_SIZE = 16.sp

@Composable
private fun ReaderHeaderDetails(content: MessageReaderPageContent, onAction: ((MessageReaderPageAction) -> Unit)?) {
    var expanded by remember(content.sender, content.subject) { mutableStateOf(false) }
    val header = content.headerState(expanded)
    ReaderMessageHeader(
        header = header,
        onToggle = { expanded = header.toggled().expanded },
        senderActions = if (onAction == null) ReaderSenderActions() else content.senderActions(),
        onSenderAction = { onAction?.invoke(it.pageAction()) },
    )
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

/** Whether the message can be answered: it is loaded in full, as plain text, and nothing else is running. */
internal val MessageReaderPageContent.canRespond: Boolean
    get() = !busy && complete && plainText

/** Reply, forward and paging actions for this message, by Thunderbird's reply rules. */
fun MessageReaderPageContent.readerActions(): Set<MessageReaderAction> =
    availableReaderActions(replyActions, canRespond, previousAvailable, nextAvailable, busy)

/** Match the mobile reader's order to the current folder list; never cross a list boundary. */
fun <T> adjacentMessage(messages: List<T>, current: T, offset: Int): T? {
    require(offset == -1 || offset == 1)
    val position = messages.indexOf(current)
    return if (position < 0) null else messages.getOrNull(position + offset)
}
