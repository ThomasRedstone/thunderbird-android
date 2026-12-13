package net.thunderbird.feature.account.server.settings.ui.incoming.content

import androidx.compose.foundation.lazy.LazyListScope
import app.k9mail.feature.account.common.ui.item.defaultItemPadding
import net.thunderbird.components.ui.bolt.molecule.input.CheckboxInput
import net.thunderbird.components.ui.bolt.molecule.input.TextInput
import net.thunderbird.feature.account.server.settings.resources.Res
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_incoming_imap_compression_label
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_incoming_imap_namespace_label
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_incoming_imap_prefix_label
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_incoming_imap_send_client_info_label
import net.thunderbird.feature.account.server.settings.ui.common.mapper.toResourceString
import net.thunderbird.feature.account.server.settings.ui.incoming.IncomingServerSettingsContract.Event
import net.thunderbird.feature.account.server.settings.ui.incoming.IncomingServerSettingsContract.State
import org.jetbrains.compose.resources.stringResource

internal fun LazyListScope.imapFormItems(
    state: State,
    onEvent: (Event) -> Unit,
) {
    item {
        CheckboxInput(
            text = stringResource(Res.string.account_server_settings_incoming_imap_namespace_label),
            checked = state.imapAutodetectNamespaceEnabled,
            onCheckedChange = { onEvent(Event.ImapAutoDetectNamespaceChanged(it)) },
            contentPadding = defaultItemPadding(),
        )
    }

    item {
        if (state.imapAutodetectNamespaceEnabled) {
            TextInput(
                onTextChange = {},
                label = stringResource(Res.string.account_server_settings_incoming_imap_prefix_label),
                contentPadding = defaultItemPadding(),
                isEnabled = false,
            )
        } else {
            TextInput(
                text = state.imapPrefix.value,
                errorMessage = state.imapPrefix.error?.toResourceString()?.let { stringResource(it) },
                onTextChange = { onEvent(Event.ImapPrefixChanged(it)) },
                label = stringResource(Res.string.account_server_settings_incoming_imap_prefix_label),
                contentPadding = defaultItemPadding(),
            )
        }
    }

    item {
        CheckboxInput(
            text = stringResource(Res.string.account_server_settings_incoming_imap_compression_label),
            checked = state.imapUseCompression,
            onCheckedChange = { onEvent(Event.ImapUseCompressionChanged(it)) },
            contentPadding = defaultItemPadding(),
        )
    }

    item {
        CheckboxInput(
            text = stringResource(Res.string.account_server_settings_incoming_imap_send_client_info_label),
            checked = state.imapSendClientInfo,
            onCheckedChange = { onEvent(Event.ImapSendClientInfoChanged(it)) },
            contentPadding = defaultItemPadding(),
        )
    }
}
