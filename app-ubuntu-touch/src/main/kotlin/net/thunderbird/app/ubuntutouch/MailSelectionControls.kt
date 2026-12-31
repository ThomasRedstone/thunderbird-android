package net.thunderbird.app.ubuntutouch

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.thunderbird.app.ubuntutouch.ui.LiveMailEvent
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.app.ubuntutouch.ui.messageLabel
import net.thunderbird.components.ui.bolt.atom.button.ButtonText

internal fun selectionLabel(state: LiveMailState, key: MailMessageKey): String =
    if (!state.selection.active) {
        ""
    } else if (key in state.selection.keys) {
        "Selected · "
    } else {
        "Select · "
    }

@Composable
internal fun MailFolderMessageButton(state: LiveMailState, message: MailSummary, onEvent: (LiveMailEvent) -> Unit) {
    val key = MailMessageKey(checkNotNull(state.account), checkNotNull(state.folder).id, message.id)
    ButtonText(
        selectionLabel(state, key) + messageLabel(message),
        {
            onEvent(
                if (state.selection.active) {
                    LiveMailEvent.Selection(MailSelectionAction.Toggle(key))
                } else {
                    LiveMailEvent.OpenMessage(message.id)
                },
            )
        },
        Modifier.fillMaxWidth().heightIn(min = 64.dp),
        enabled = !state.busy,
    )
}
