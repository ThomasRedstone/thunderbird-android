package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import net.thunderbird.app.ubuntutouch.ComposeField
import net.thunderbird.app.ubuntutouch.ComposerEvent
import net.thunderbird.app.ubuntutouch.ComposerState
import net.thunderbird.app.ubuntutouch.MailOperationStatus
import net.thunderbird.app.ubuntutouch.OutgoingMailStore
import net.thunderbird.app.ubuntutouch.OutgoingState
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_action_back
import net.thunderbird.app.ubuntutouch.resources.ut_action_cancel
import net.thunderbird.app.ubuntutouch.resources.ut_compose_add_attachment
import net.thunderbird.app.ubuntutouch.resources.ut_compose_confirm_discard_message
import net.thunderbird.app.ubuntutouch.resources.ut_compose_confirm_discard_title
import net.thunderbird.app.ubuntutouch.resources.ut_compose_discard
import net.thunderbird.app.ubuntutouch.resources.ut_compose_read_receipt
import net.thunderbird.app.ubuntutouch.resources.ut_compose_save_draft
import net.thunderbird.app.ubuntutouch.resources.ut_compose_send
import net.thunderbird.app.ubuntutouch.resources.ut_compose_title_compose
import net.thunderbird.app.ubuntutouch.resources.ut_compose_title_forward
import net.thunderbird.app.ubuntutouch.resources.ut_compose_title_reply
import net.thunderbird.app.ubuntutouch.resources.ut_recipient_bcc
import net.thunderbird.app.ubuntutouch.resources.ut_recipient_cc
import net.thunderbird.components.ui.bolt.atom.DropdownMenuBox
import net.thunderbird.components.ui.bolt.atom.button.ButtonIcon
import net.thunderbird.components.ui.bolt.atom.icon.Icons
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.organism.AlertDialog
import net.thunderbird.components.ui.bolt.organism.TopAppBar
import net.thunderbird.feature.mail.message.composer.ui.AttachmentStrip
import net.thunderbird.feature.mail.message.composer.ui.ComposeAttachmentItem
import net.thunderbird.feature.mail.message.composer.ui.EmptySubjectNotice
import org.jetbrains.compose.resources.stringResource

/**
 * Thunderbird's MessageCompose: an app bar (back, title, attach, send, overflow) over the From, To, Cc, Bcc and
 * Subject rows and the body. A selected item that is not a draft, or no selection, is the account's Outbox.
 */
@Composable
internal fun ComposerScreen(
    state: ComposerState,
    onEvent: (ComposerEvent) -> Unit,
    attach: ComposerAttach? = null,
) {
    if (state.selected?.state == OutgoingState.DRAFT) {
        ComposerEditor(state, onEvent, attach)
    } else {
        OutboxScreen(state, onEvent)
    }
}

@Composable
private fun ComposerEditor(state: ComposerState, onEvent: (ComposerEvent) -> Unit, attach: ComposerAttach?) {
    var confirmDiscard by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = composeTitle(state),
            navigationIcon = { BackIcon(state, onEvent) },
            actions = {
                ButtonIcon(
                    onClick = { attach?.choose?.invoke() },
                    imageVector = Icons.Outlined.Attachment,
                    enabled = attach != null && !state.busy,
                    contentDescription = stringResource(Res.string.ut_compose_add_attachment),
                )
                ButtonIcon(
                    onClick = { onEvent(ComposerEvent.Queue) },
                    imageVector = Icons.Outlined.Send,
                    enabled = !state.busy,
                    contentDescription = stringResource(Res.string.ut_compose_send),
                )
                ComposerOverflow(composerMenu(state, onEvent) { confirmDiscard = true }, !state.busy)
            },
        )
        ComposerStatus(state, onEvent)
        if (state.emptySubjectNotified) EmptySubjectNotice()
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            ComposerFields(state, onEvent)
            AttachmentList(state, onEvent, removable = true)
            attach?.panel?.invoke()
        }
    }
    if (confirmDiscard) {
        AlertDialog(
            title = stringResource(Res.string.ut_compose_confirm_discard_title),
            text = stringResource(Res.string.ut_compose_confirm_discard_message),
            confirmText = stringResource(Res.string.ut_compose_discard),
            onConfirmClick = {
                confirmDiscard = false
                onEvent(ComposerEvent.Discard)
            },
            onDismissRequest = { confirmDiscard = false },
            dismissText = stringResource(Res.string.ut_action_cancel),
            onDismissClick = { confirmDiscard = false },
        )
    }
}

@Composable
internal fun BackIcon(state: ComposerState, onEvent: (ComposerEvent) -> Unit) {
    ButtonIcon(
        onClick = { onEvent(ComposerEvent.Back) },
        imageVector = Icons.Outlined.ArrowBack,
        enabled = !state.busy,
        contentDescription = stringResource(Res.string.ut_action_back),
    )
}

@Composable
private fun ComposerStatus(state: ComposerState, onEvent: (ComposerEvent) -> Unit) {
    if (!state.busy && !state.canCancel && state.notice == null) return
    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        MailOperationStatus(state.busy, state.canCancel, state.cancelling, "Cancel sending") {
            onEvent(ComposerEvent.Cancel)
        }
        state.notice?.let { TextBodyLarge(it) }
    }
}

/** Thunderbird's compose_title_*: Reply for a reply (it has In-Reply-To), Forward for a "Fwd:" subject. */
@Composable
private fun composeTitle(state: ComposerState): String {
    val selected = state.selected
    val subject = state.fields[ComposeField.SUBJECT]?.text ?: selected?.subject.orEmpty()
    return stringResource(
        when {
            selected?.inReplyTo?.isNotBlank() == true -> Res.string.ut_compose_title_reply
            subject.trimStart().startsWith("Fwd:", ignoreCase = true) -> Res.string.ut_compose_title_forward
            else -> Res.string.ut_compose_title_compose
        },
    )
}

/** The overflow menu of MessageCompose: save as draft, read receipt, show Cc/Bcc and discard. */
@Composable
private fun composerMenu(
    state: ComposerState,
    onEvent: (ComposerEvent) -> Unit,
    discard: () -> Unit,
): ImmutableList<MailMenuEntry> = buildList {
    add(MailMenuEntry(stringResource(Res.string.ut_compose_save_draft)) { onEvent(ComposerEvent.Save) })
    // Thunderbird's checkable "Read receipt" item; the menu has no check boxes, so a tick marks it as requested
    val receipt = stringResource(Res.string.ut_compose_read_receipt) + if (state.readReceipt) " ✓" else ""
    add(MailMenuEntry(receipt) { onEvent(ComposerEvent.ReadReceipt(!state.readReceipt)) })
    if (!(state.ccBcc.cc && state.ccBcc.bcc)) {
        val label = "${stringResource(Res.string.ut_recipient_cc)}/${stringResource(Res.string.ut_recipient_bcc)}"
        add(MailMenuEntry(label) { onEvent(ComposerEvent.ExpandCcBcc) })
    }
    add(MailMenuEntry(stringResource(Res.string.ut_compose_discard), discard))
}.toImmutableList()

@Composable
private fun ComposerOverflow(menu: ImmutableList<MailMenuEntry>, enabled: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    DropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        options = menu,
        onItemSelected = {
            expanded = false
            it.onClick()
        },
        enabled = enabled,
        optionToString = { it.label },
    ) {
        ButtonIcon(
            onClick = { expanded = true },
            imageVector = Icons.Outlined.MoreVert,
            enabled = enabled,
            contentDescription = "More options",
        )
    }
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
