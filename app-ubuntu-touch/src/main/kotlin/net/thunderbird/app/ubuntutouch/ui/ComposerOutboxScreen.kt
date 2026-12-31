package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.thunderbird.app.ubuntutouch.ComposerEvent
import net.thunderbird.app.ubuntutouch.ComposerState
import net.thunderbird.app.ubuntutouch.MailOperationStatus
import net.thunderbird.app.ubuntutouch.OutgoingState
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_outbox_title
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.atom.text.TextTitleLarge
import net.thunderbird.components.ui.bolt.organism.TopAppBar
import org.jetbrains.compose.resources.stringResource

/**
 * The account's Outbox: queued, failed and uncertain messages with their retry controls, the drafts kept on this
 * device, and the Sent folder setting. Thunderbird shows these as the Outbox folder; Write no longer passes here.
 */
@Composable
internal fun OutboxScreen(state: ComposerState, onEvent: (ComposerEvent) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = stringResource(Res.string.ut_outbox_title),
            navigationIcon = { BackIcon(state, onEvent) },
        )
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MailOperationStatus(state.busy, state.canCancel, state.cancelling, "Cancel sending") {
                onEvent(ComposerEvent.Cancel)
            }
            state.notice?.let { TextBodyLarge(it) }
            when {
                state.selected != null -> OutgoingDetails(state, onEvent)

                state.account != null -> OutboxItems(state, onEvent)

                else -> {
                    if (state.accounts.isEmpty()) TextBodyLarge("Add an account in Accounts to write mail.")
                    state.accounts.forEach { account ->
                        ButtonText(account.displayName, { onEvent(ComposerEvent.Account(account.id)) })
                    }
                }
            }
        }
    }
}

@Composable
private fun OutboxItems(state: ComposerState, onEvent: (ComposerEvent) -> Unit) {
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

        OutgoingState.SENT -> TextBodyLarge("Accepted by SMTP. Thunderbird files the Sent copy.")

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
    if (state.sentFolders.isEmpty()) TextBodyLarge("Sync the account in Mailboxes to select a server Sent folder.")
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
