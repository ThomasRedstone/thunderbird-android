package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import com.fsck.k9.mail.Part
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.thunderbird.app.ubuntutouch.MailContent
import net.thunderbird.app.ubuntutouch.MessageHtmlDocument
import net.thunderbird.app.ubuntutouch.readerDate
import net.thunderbird.app.ubuntutouch.readerRecipientGroups
import net.thunderbird.app.ubuntutouch.readerRecipients
import net.thunderbird.app.ubuntutouch.readerSender
import net.thunderbird.app.ubuntutouch.readerSenderAddress
import net.thunderbird.app.ubuntutouch.spansAccounts
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderRemoteContent
import net.thunderbird.feature.mail.message.reader.api.ui.MessageReaderPageContent
import net.thunderbird.feature.mail.message.reader.api.ui.attachment.AttachmentUiItem

@Composable
internal fun rememberHasRemoteImages(html: String?) = produceState(false, html) {
    value = withContext(Dispatchers.Default) { html?.let { MessageHtmlDocument(it, "").hasRemoteImages } == true }
}

internal fun readerPageContent(
    state: LiveMailState,
    content: MailContent,
    previousAvailable: Boolean,
    nextAvailable: Boolean,
    hostedAttachments: List<AttachmentUiItem<Part>>,
    remoteContent: ReaderRemoteContent,
): MessageReaderPageContent {
    val accountAddress = state.accounts.find { it.id == state.account }?.address
    return MessageReaderPageContent(
        subject = content.summary.subject,
        sender = content.readerSender(),
        senderAddress = content.readerSenderAddress(),
        body = content.body,
        // Thunderbird shows the account chip only where the list mixes accounts (unified inbox, all accounts).
        accountName = state.accounts.find { it.id == state.account }?.displayName
            ?.takeIf { state.searchScope.spansAccounts },
        recipients = content.readerRecipients(accountAddress),
        recipientGroups = content.readerRecipientGroups(accountAddress),
        date = content.readerDate(),
        replyActions = content.replyActions,
        complete = content.complete,
        plainText = content.plainText,
        unread = content.summary.unread,
        starred = content.summary.starred,
        previousAvailable = previousAvailable,
        nextAvailable = nextAvailable,
        busy = state.busy,
        attachments = hostedAttachments,
        remoteContent = remoteContent,
    )
}
