package net.thunderbird.app.ubuntutouch

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.fsck.k9.mail.Part
import net.thunderbird.app.ubuntutouch.ui.LiveMailEvent
import net.thunderbird.core.common.mail.Flag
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

    fun openActions() = viewModel.event(MessageReaderViewContract.Event.OpenMessageReaderBottomSheet())

    fun closeActions() = viewModel.event(MessageReaderViewContract.Event.CloseMessageReaderBottomSheet())

    val effects get() = viewModel.effect
}

internal data class MailReaderHostState(
    val host: MailReaderHost,
    val attachments: List<AttachmentUiItem<Part>>,
    val showActions: Boolean,
)

@Composable
internal fun rememberMailReaderHost(
    content: MailContent,
    onEffect: (MessageReaderViewContract.Effect) -> Unit,
): MailReaderHostState {
    val host = remember { MailReaderHost(MessageReaderViewModel(UtAttachmentViewInfoMapper())) }
    LaunchedEffect(content.attachments) { host.load(content) }
    LaunchedEffect(host) { host.effects.collect(onEffect) }
    val state by host.attachments.collectAsState()
    return MailReaderHostState(host, state.attachments, state.showReaderActionsBottomSheet)
}

/** UT's handling of what Thunderbird's reader model asks for: its reply, forward, flag and paging events. */
internal fun MessageReaderViewContract.Effect.toLiveMailEvent(
    content: MailContent,
    previous: String?,
    next: String?,
): LiveMailEvent? = when (this) {
    MessageReaderViewContract.Effect.TriggerOnReplyListener -> LiveMailEvent.Respond(ResponseMode.REPLY)

    MessageReaderViewContract.Effect.TriggerOnReplyAllListener -> LiveMailEvent.Respond(ResponseMode.REPLY_ALL)

    MessageReaderViewContract.Effect.TriggerOnForwardListener -> LiveMailEvent.Respond(ResponseMode.FORWARD)

    MessageReaderViewContract.Effect.TriggerOnToggleStarListener ->
        LiveMailEvent.ChangeFlag(Flag.FLAGGED, !content.summary.starred)

    MessageReaderViewContract.Effect.TriggerOnPreviousListener -> previous?.let(LiveMailEvent::OpenMessage)

    MessageReaderViewContract.Effect.TriggerOnNextListener -> next?.let(LiveMailEvent::OpenMessage)
}
