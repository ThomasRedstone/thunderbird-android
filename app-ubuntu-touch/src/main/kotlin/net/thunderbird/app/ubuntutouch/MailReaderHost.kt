package net.thunderbird.app.ubuntutouch

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.fsck.k9.mail.Part
import net.thunderbird.feature.mail.message.reader.api.domain.MessageReaderAction
import net.thunderbird.feature.mail.message.reader.api.ui.MessageReaderViewContract
import net.thunderbird.feature.mail.message.reader.api.ui.attachment.AttachmentUiItem
import net.thunderbird.feature.mail.message.reader.impl.ui.MessageReaderViewModel

/**
 * Hosts Thunderbird's [MessageReaderViewModel]: it owns the attachment list and turns a Reply or Reply all click
 * into the effect that starts the response. UT keeps only the mapping from its own store and the effect wiring.
 */
internal class MailReaderHost(private val viewModel: MessageReaderViewModel) {
    val attachments get() = viewModel.state

    fun load(content: MailContent) = viewModel.event(
        MessageReaderViewContract.Event.UpdateAttachments(
            nonInlineAttachments = content.readerAttachmentMetadata(),
            extraNonInlineAttachments = emptyList(),
        ),
    )

    fun click(action: MessageReaderAction) =
        viewModel.event(MessageReaderViewContract.Event.OnMessageReaderBottomSheetActionClick(action))

    val effects get() = viewModel.effect
}

@Composable
internal fun rememberMailReaderHost(
    content: MailContent,
    onEffect: (MessageReaderViewContract.Effect) -> Unit,
): Pair<MailReaderHost, List<AttachmentUiItem<Part>>> {
    val host = remember { MailReaderHost(MessageReaderViewModel(UtAttachmentViewInfoMapper())) }
    LaunchedEffect(content.attachments) { host.load(content) }
    LaunchedEffect(host) { host.effects.collect(onEffect) }
    val state by host.attachments.collectAsState()
    return host to state.attachments
}

internal fun MessageReaderViewContract.Effect.responseMode() = when (this) {
    MessageReaderViewContract.Effect.TriggerOnReplyListener -> ResponseMode.REPLY
    MessageReaderViewContract.Effect.TriggerOnReplyAllListener -> ResponseMode.REPLY_ALL
}
