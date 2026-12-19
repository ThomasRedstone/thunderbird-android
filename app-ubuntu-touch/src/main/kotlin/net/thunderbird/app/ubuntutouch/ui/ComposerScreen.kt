package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import com.fsck.k9.message.QuotedTextMode
import net.thunderbird.app.ubuntutouch.ComposeField
import net.thunderbird.app.ubuntutouch.ComposerEvent
import net.thunderbird.app.ubuntutouch.ComposerState
import net.thunderbird.app.ubuntutouch.MailOperationStatus
import net.thunderbird.app.ubuntutouch.MaliitKeyboard
import net.thunderbird.app.ubuntutouch.MaliitTextEdit
import net.thunderbird.app.ubuntutouch.OutgoingMailStore
import net.thunderbird.app.ubuntutouch.OutgoingState
import net.thunderbird.app.ubuntutouch.SentCopyState
import net.thunderbird.app.ubuntutouch.UtQuoteResources
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_action_back
import net.thunderbird.app.ubuntutouch.silentEngineLogger
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.atom.text.TextTitleLarge
import net.thunderbird.components.ui.bolt.atom.textfield.TextFieldOutlined
import net.thunderbird.feature.mail.message.composer.response.UserInputEmailAddressParser
import net.thunderbird.feature.mail.message.composer.ui.AttachmentStrip
import net.thunderbird.feature.mail.message.composer.ui.CcBccExpander
import net.thunderbird.feature.mail.message.composer.ui.ComposeAttachmentItem
import net.thunderbird.feature.mail.message.composer.ui.EmptySubjectNotice
import net.thunderbird.feature.mail.message.composer.ui.IdentityPicker
import net.thunderbird.feature.mail.message.composer.ui.QuotedTextToggle
import net.thunderbird.feature.mail.message.composer.ui.RecipientField
import net.thunderbird.feature.mail.message.composer.ui.RecipientTokenizer
import net.thunderbird.feature.mail.message.composer.ui.UserInputRecipientTokenizer
import net.thunderbird.feature.mail.message.composer.ui.splitRecipientText
import net.thunderbird.feature.mail.message.composer.ui.visibleBody
import net.thunderbird.feature.mail.message.composer.ui.withEditedBody
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ComposerScreen(
    state: ComposerState,
    onEvent: (ComposerEvent) -> Unit,
    keyboard: MaliitKeyboard?,
    attach: (@Composable () -> Unit)? = null,
) {
    val height = keyboard?.height?.collectAsState()?.value ?: 0
    val windowHeight = LocalWindowInfo.current.containerSize.height.coerceAtLeast(0)
    val inset = with(LocalDensity.current) { height.coerceIn(0, windowHeight).toDp() }
    Column(
        Modifier.fillMaxSize().padding(16.dp).padding(bottom = inset).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextTitleLarge("Drafts and outbox")
        if (state.account != null) {
            ButtonText(stringResource(Res.string.ut_action_back), {
                keyboard?.focus(false)
                onEvent(ComposerEvent.Back)
            }, enabled = !state.busy)
        }
        MailOperationStatus(
            state.busy,
            state.canCancel,
            state.cancelling,
            if (state.selected?.state ==
                OutgoingState.SENT
            ) {
                "Cancel saving copy"
            } else {
                "Cancel sending"
            },
        ) {
            onEvent(ComposerEvent.Cancel)
        }
        state.notice?.let { TextBodyLarge(it) }
        when {
            state.selected?.state == OutgoingState.DRAFT -> ComposerEditor(state, onEvent, keyboard, attach)

            state.selected != null -> OutgoingDetails(state, onEvent)

            state.account != null -> {
                ButtonText("New message", { onEvent(ComposerEvent.New) }, enabled = !state.busy)
                if (state.items.isEmpty()) TextBodyLarge("No drafts or outgoing messages")
                state.items.forEach { item ->
                    ButtonText(
                        "${item.subject.ifBlank { "(No subject)" }} · ${outgoingLabel(item.state)}",
                        { onEvent(ComposerEvent.Open(item.id)) },
                        enabled = !state.busy,
                    )
                }
                ButtonText("Sent folder settings", { onEvent(ComposerEvent.SentSettings) }, enabled = !state.busy)
                if (state.showSentSettings) SentFolderPicker(state, onEvent)
            }

            else -> {
                if (state.accounts.isEmpty()) TextBodyLarge("Add an account in Accounts to write mail.")
                state.accounts.forEach { account ->
                    ButtonText(account.displayName, { onEvent(ComposerEvent.Account(account.id)) })
                }
            }
        }
    }
}

@Composable
private fun ComposerEditor(
    state: ComposerState,
    onEvent: (ComposerEvent) -> Unit,
    keyboard: MaliitKeyboard?,
    attach: (@Composable () -> Unit)?,
) {
    val focus = rememberComposerFocus(state, onEvent, keyboard)
    ComposerFields(state, onEvent, focus)
    if (state.emptySubjectNotified) EmptySubjectNotice()
    AttachmentList(state, onEvent, removable = true)
    attach?.invoke()
    TextBodyLarge(if (state.dirty) "Unsaved changes · Saving automatically…" else "Draft saved locally")
    ButtonText("Save draft", { onEvent(ComposerEvent.Save) }, enabled = !state.busy)
    ButtonText("Queue message", {
        keyboard?.focus(false)
        onEvent(ComposerEvent.Queue)
    }, enabled = !state.busy)
    TextBodyLarge("Queueing saves the message offline. Use Send now in the outbox to contact the server.")
}

@Composable
private fun ComposerFields(
    state: ComposerState,
    onEvent: (ComposerEvent) -> Unit,
    focus: (ComposeField, Boolean) -> Unit,
) {
    val tokenizer = remember { UserInputRecipientTokenizer(UserInputEmailAddressParser(silentEngineLogger)) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        IdentityPicker(state.identities, state.identity, { onEvent(ComposerEvent.Identity(it)) }, !state.busy)
        ComposerField(ComposeField.TO, state, onEvent, focus, tokenizer)
        CcBccExpander(state.ccBcc, { onEvent(ComposerEvent.ExpandCcBcc) }, !state.busy)
        if (state.ccBcc.cc) ComposerField(ComposeField.CC, state, onEvent, focus, tokenizer)
        if (state.ccBcc.bcc) ComposerField(ComposeField.BCC, state, onEvent, focus, tokenizer)
        ComposerField(ComposeField.SUBJECT, state, onEvent, focus, tokenizer)
        QuotedTextToggle(state.quoteMode, { onEvent(ComposerEvent.QuotedText(it)) }, !state.busy)
        ComposerField(ComposeField.BODY, state, onEvent, focus, tokenizer)
    }
}

@Composable
private fun ComposerField(
    field: ComposeField,
    state: ComposerState,
    onEvent: (ComposerEvent) -> Unit,
    focus: (ComposeField, Boolean) -> Unit,
    tokenizer: RecipientTokenizer,
) {
    val value = state.fields.getValue(field)
    val isRecipient = field in RECIPIENT_FIELDS
    if (isRecipient) {
        RecipientField(
            value,
            { onEvent(ComposerEvent.Change(field, it)) },
            tokenizer,
            field.label,
            Modifier.onFocusChanged { focus(field, it.isFocused) },
            enabled = !state.busy,
        )
        RecipientSuggestions(value, !state.busy) { onEvent(ComposerEvent.Change(field, it)) }
        return
    }
    val hidden = field == ComposeField.BODY && state.quoteMode == QuotedTextMode.HIDE
    val shown = if (hidden) {
        val text = visibleBody(value.text, QuotedTextMode.HIDE, QUOTE_SEPARATOR)
        value.copy(
            text = text,
            selection = TextRange(
                value.selection.start.coerceAtMost(text.length),
                value.selection.end.coerceAtMost(text.length),
            ),
        )
    } else {
        value
    }
    TextFieldOutlined(
        shown,
        {
            val edited = if (hidden) {
                it.copy(
                    text = withEditedBody(value.text, QuotedTextMode.HIDE, it.text, QUOTE_SEPARATOR),
                )
            } else {
                it
            }
            onEvent(ComposerEvent.Change(field, edited))
        },
        Modifier.fillMaxWidth().onFocusChanged { focus(field, it.isFocused) },
        label = field.label,
        isSingleLine = field != ComposeField.BODY,
        isEnabled = !state.busy,
    )
    if (field == ComposeField.BODY) state.signature?.let { TextBodyLarge("Signature added when queued:\n$it") }
}

@Composable
internal fun AttachmentList(state: ComposerState, onEvent: (ComposerEvent) -> Unit, removable: Boolean) {
    AttachmentStrip(
        attachments = state.attachments.map { ComposeAttachmentItem(it.id, it.name, it.size) },
        onRemove = if (removable) ({ id -> onEvent(ComposerEvent.RemoveAttachment(id)) }) else null,
        enabled = !state.busy,
        limitBytes = if (removable) OutgoingMailStore.MAX_ATTACHMENT_BYTES else null,
    )
}

@Composable
private fun OutgoingDetails(state: ComposerState, onEvent: (ComposerEvent) -> Unit) {
    val item = checkNotNull(state.selected)
    TextTitleLarge(outgoingLabel(item.state))
    TextBodyLarge("To: ${item.recipients}")
    if (item.cc.isNotBlank()) TextBodyLarge("Cc: ${item.cc}")
    if (item.bcc.isNotBlank()) TextBodyLarge("Bcc: ${item.bcc}")
    TextTitleLarge(item.subject.ifBlank { "(No subject)" })
    TextBodyLarge(item.body)
    AttachmentList(state, onEvent, removable = false)
    item.error?.let { TextBodyLarge("Reason: $it") }
    if (item.hasUncertainAttempt && item.state in setOf(OutgoingState.QUEUED, OutgoingState.FAILED)) {
        UncertainDelivery(state, onEvent)
        return
    }
    if (item.hasUncertainAttempt && item.state == OutgoingState.SENT) {
        TextBodyLarge("An earlier attempt had an unknown result. This accepted attempt may be a duplicate.")
    }
    when (item.state) {
        OutgoingState.QUEUED -> ButtonText("Send now", { onEvent(ComposerEvent.Send) }, enabled = !state.busy)

        OutgoingState.FAILED -> {
            TextBodyLarge("The server did not accept this attempt. Check the connection and account settings.")
            ButtonText("Retry sending", { onEvent(ComposerEvent.Retry) }, enabled = !state.busy)
        }

        OutgoingState.UNCERTAIN -> UncertainDelivery(state, onEvent)

        OutgoingState.SENT -> SentCopyDetails(state, onEvent)

        OutgoingState.SENDING -> TextBodyLarge("An attempt is in progress. It will not be sent again automatically.")

        OutgoingState.DRAFT -> Unit
    }
}

@Composable
private fun SentFolderPicker(state: ComposerState, onEvent: (ComposerEvent) -> Unit) {
    TextBodyLarge("New server copies: ${state.sentTarget ?: "No Sent folder selected"}")
    state.sentFolders.forEach { folder ->
        ButtonText(
            "Use ${folder.name} for Sent copies",
            { onEvent(ComposerEvent.SentFolder(folder.id)) },
            enabled = !state.busy,
        )
    }
    ButtonText("Keep local copies only", { onEvent(ComposerEvent.SentFolder(null)) }, enabled = !state.busy)
    if (state.sentFolders.isEmpty()) TextBodyLarge("Refresh folders in Mailboxes to select a server Sent folder.")
}

@Composable
private fun SentCopyDetails(state: ComposerState, onEvent: (ComposerEvent) -> Unit) {
    TextBodyLarge("Accepted by SMTP. Saving a copy never sends the message again.")
    val copy = state.sentCopy
    when (copy?.state) {
        SentCopyState.SAVED -> {
            TextBodyLarge("Server copy saved in ${copy.folder}.")
            if (copy.hasUncertainAttempt) {
                TextBodyLarge(
                    "An earlier copy attempt was unconfirmed. Check Sent for duplicates.",
                )
            }
        }

        SentCopyState.WORKING -> TextBodyLarge(
            if (state.busy) "Saving server copy…" else "Copy operation is unfinished. Reopen the app before retrying.",
        )

        SentCopyState.UNKNOWN -> {
            TextBodyLarge("Copy in ${copy.folder} is unconfirmed. Check before saving another copy.")
            ButtonText("Check Sent folder", { onEvent(ComposerEvent.FileSent) }, enabled = !state.busy)
            if (state.confirmCopy) {
                TextBodyLarge("Another copy may create a duplicate in Sent.")
                ButtonText("Save copy despite duplicate risk", {
                    onEvent(ComposerEvent.ConfirmCopy)
                }, enabled = !state.busy)
                ButtonText("Keep unconfirmed copy", { onEvent(ComposerEvent.CancelCopy) }, enabled = !state.busy)
            } else {
                ButtonText("Review saving another copy", { onEvent(ComposerEvent.ReviewCopy) }, enabled = !state.busy)
            }
        }

        else -> {
            if (state.sentTarget != null) {
                ButtonText("Save server copy", { onEvent(ComposerEvent.FileSent) }, enabled = !state.busy)
            } else {
                TextBodyLarge("Select a Sent folder from the drafts/outbox list to save a server copy.")
            }
        }
    }
}

@Composable
private fun UncertainDelivery(state: ComposerState, onEvent: (ComposerEvent) -> Unit) {
    TextBodyLarge("Delivery is uncertain. The server may already have accepted this message. Check before retrying.")
    if (state.confirmRetry) {
        TextBodyLarge("Sending again may deliver a duplicate. Do you want to send another attempt?")
        ButtonText("Send again despite duplicate risk", { onEvent(ComposerEvent.ConfirmRetry) }, enabled = !state.busy)
        ButtonText("Keep uncertain", { onEvent(ComposerEvent.CancelRetry) }, enabled = !state.busy)
    } else {
        ButtonText("Review retry", { onEvent(ComposerEvent.Retry) }, enabled = !state.busy)
    }
}

internal fun outgoingLabel(state: OutgoingState): String = when (state) {
    OutgoingState.DRAFT -> "Draft"
    OutgoingState.QUEUED -> "Queued"
    OutgoingState.SENDING -> "Sending"
    OutgoingState.SENT -> "Accepted by SMTP"
    OutgoingState.FAILED -> "Failed"
    OutgoingState.UNCERTAIN -> "Uncertain delivery"
}

@Composable
private fun rememberComposerFocus(
    state: ComposerState,
    onEvent: (ComposerEvent) -> Unit,
    keyboard: MaliitKeyboard?,
): (ComposeField, Boolean) -> Unit {
    var focused by remember { mutableStateOf<ComposeField?>(null) }
    val latest by rememberUpdatedState(state)
    val focusManager = LocalFocusManager.current
    DisposableEffect(keyboard) { onDispose { keyboard?.focus(false) } }
    LaunchedEffect(keyboard) {
        keyboard?.events?.collect { edit ->
            val field = focused
            if (field != null && keyboard.focused && !latest.busy) {
                val pending = field in RECIPIENT_FIELDS &&
                    splitRecipientText(latest.fields[field]?.text.orEmpty()).pending.isNotBlank()
                if (edit == MaliitTextEdit.Enter && pending) {
                    onEvent(ComposerEvent.Keyboard(field, MaliitTextEdit.Commit(", ")))
                } else if (edit == MaliitTextEdit.Enter && field != ComposeField.BODY) {
                    focusManager.clearFocus()
                    keyboard.focus(false)
                } else {
                    val input = if (edit == MaliitTextEdit.Enter) MaliitTextEdit.Commit("\n") else edit
                    onEvent(ComposerEvent.Keyboard(field, input))
                }
            }
        }
    }
    return { field, hasFocus ->
        if (hasFocus) {
            focused = field
        } else if (focused == field) {
            focused = null
        }
        keyboard?.focus(hasFocus)
    }
}

private val QUOTE_SEPARATOR = UtQuoteResources.messageHeaderSeparator()
private val RECIPIENT_FIELDS = setOf(ComposeField.TO, ComposeField.CC, ComposeField.BCC)
