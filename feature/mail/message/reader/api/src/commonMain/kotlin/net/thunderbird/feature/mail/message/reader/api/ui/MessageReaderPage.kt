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
import androidx.compose.ui.unit.dp
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.atom.text.TextTitleLarge
import net.thunderbird.feature.mail.message.reader.api.domain.MessageReaderAction
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderRecipientGroup
import net.thunderbird.feature.mail.message.reader.api.domain.ReplyActions
import net.thunderbird.feature.mail.message.reader.api.domain.toMessageReaderAction
import org.jetbrains.compose.resources.stringResource
import net.thunderbird.feature.mail.message.reader.api.ui.attachment.AttachmentUiItem

/** The platform host supplies content from its own account-scoped message repository. */
data class MessageReaderPageContent(
    val subject: String,
    val sender: String,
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
) {
    override fun toString(): String = "MessageReaderPageContent(redacted)"
}

private fun MessageReaderAction.toPageAction() = when (this) {
    MessageReaderAction.Reply -> MessageReaderPageAction.REPLY
    MessageReaderAction.ReplyAll -> MessageReaderPageAction.REPLY_ALL
}

enum class MessageReaderPageAction {
    DOWNLOAD,
    REPLY,
    REPLY_ALL,
    FORWARD,
    TOGGLE_READ,
    TOGGLE_STAR,
    PREVIOUS,
    NEXT,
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
        content.accountName?.let { TextBodyLarge("Account: $it") }
        if (onAction != null) {
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                ButtonText(
                    if (content.unread) "Mark read" else "Mark unread",
                    { onAction(MessageReaderPageAction.TOGGLE_READ) },
                    enabled = !content.busy,
                )
                ButtonText(
                    if (content.starred) "Remove star" else "Star message",
                    { onAction(MessageReaderPageAction.TOGGLE_STAR) },
                    enabled = !content.busy,
                )
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                val offered = content.replyActions?.let { listOfNotNull(it.defaultAction) + it.additionalActions }
                for (action in listOf(MessageReaderAction.Reply, MessageReaderAction.ReplyAll)) {
                    if (offered != null && offered.none { it.toMessageReaderAction() == action }) continue
                    ButtonText(
                        stringResource(action.label),
                        { onAction(action.toPageAction()) },
                        enabled = content.canRespond,
                    )
                }
                ButtonText("Forward text", { onAction(MessageReaderPageAction.FORWARD) }, enabled = content.canRespond)
            }
            if (!content.plainText) TextBodyLarge("Reply and forward require a cached plain-text body in this preview.")
            Row {
                ButtonText(
                    "Previous message",
                    { onAction(MessageReaderPageAction.PREVIOUS) },
                    enabled = !content.busy && content.previousAvailable,
                )
                ButtonText(
                    "Next message",
                    { onAction(MessageReaderPageAction.NEXT) },
                    enabled = !content.busy && content.nextAvailable,
                )
            }
        }
        SelectionContainer { TextBodyLarge(content.body) }
        ReaderAttachments(content, onAttachment)
    }
}

@Composable
private fun ReaderHeaderDetails(content: MessageReaderPageContent) {
    var expanded by remember(content.sender, content.subject) { mutableStateOf(false) }
    TextBodyLarge(content.sender)
    content.date?.takeIf { it.isNotBlank() }?.let { TextBodyLarge(it) }
    if (expanded && content.recipientGroups.isNotEmpty()) {
        content.recipientGroups.forEach { group ->
            TextBodyLarge("${group.kind}: ${group.names.joinToString(", ")}")
        }
    } else {
        content.recipients?.takeIf { it.isNotBlank() }?.let { TextBodyLarge("To: $it") }
    }
    if (content.recipientGroups.isNotEmpty()) {
        ButtonText(if (expanded) "Hide recipients" else "Show all recipients", { expanded = !expanded })
    }
}

@Composable
private fun ReaderAttachments(content: MessageReaderPageContent, onAttachment: ((Int) -> Unit)?) {
    if (!content.complete) {
        TextBodyLarge("Download the complete message to list attachments.")
    } else if (content.attachments.isNotEmpty()) {
        TextBodyLarge("Attachments (${content.attachments.size})")
        content.attachments.forEachIndexed { index, attachment ->
            val name = attachment.filename ?: "attachment"
            if (onAttachment == null) {
                TextBodyLarge(name)
            } else {
                ButtonText("Save $name", { onAttachment(index) }, enabled = !content.busy)
            }
            attachment.mimeType?.let { TextBodyLarge(it) }
            if (attachment.formattedSize.isNotBlank()) TextBodyLarge(attachment.formattedSize)
        }
    }
}

private val MessageReaderPageContent.canRespond: Boolean
    get() = !busy && complete && plainText

/** Match the mobile reader's order to the current folder list; never cross a list boundary. */
fun <T> adjacentMessage(messages: List<T>, current: T, offset: Int): T? {
    require(offset == -1 || offset == 1)
    val position = messages.indexOf(current)
    return if (position < 0) null else messages.getOrNull(position + offset)
}
