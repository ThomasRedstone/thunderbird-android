package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import net.thunderbird.app.ubuntutouch.MaliitKeyboard
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_action_back
import net.thunderbird.app.ubuntutouch.resources.ut_action_remote_search
import net.thunderbird.app.ubuntutouch.resources.ut_remote_search_error
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ServerSearchPanel(
    mailbox: LiveMailState,
    current: ServerSearchState?,
    onSearchEvent: (ServerSearchEvent) -> Unit,
    keyboard: MaliitKeyboard?,
    reloadCache: () -> Unit,
    content: @Composable () -> Unit,
) {
    var searching by remember { mutableStateOf(false) }
    val exit = {
        keyboard?.focus(false)
        searching = false
        reloadCache()
    }
    if (searching && current != null) {
        Column(
            Modifier.fillMaxSize().mailBack(!current.busy) {
                if (current.content == null) exit() else onSearchEvent(ServerSearchEvent.Back)
            },
        ) {
            ButtonText(stringResource(Res.string.ut_action_back), exit, enabled = !current.busy)
            ServerSearchScreen(current, onSearchEvent, keyboard)
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            val request = mailbox.serverSearchRequest()
            if (current != null && request != null) {
                ButtonText(stringResource(Res.string.ut_action_remote_search), {
                    keyboard?.focus(false)
                    onSearchEvent(request)
                    searching = true
                })
            }
            content()
        }
    }
}

internal fun LiveMailState.serverSearchRequest(): ServerSearchEvent.Open? {
    val owner = account
    val readable = content == null && source == null && !searchAllFolders
    return if (!busy && readable && owner != null) folder?.let { ServerSearchEvent.Open(owner, it) } else null
}

/** Thunderbird's "Search on server" action for the typed query, and its failure string. */
@Composable
internal fun ServerSearchControls(state: LiveMailState, onEvent: (LiveMailEvent) -> Unit) {
    if (state.serverSearch && state.query.isNotBlank() && !state.searchAllFolders) {
        ButtonText(
            stringResource(Res.string.ut_action_remote_search),
            { onEvent(LiveMailEvent.SearchOnServer) },
            Modifier.testTag("mail-search-on-server"),
            enabled = !state.busy,
        )
    }
    if (state.serverSearchFailed) TextBodyLarge(stringResource(Res.string.ut_remote_search_error))
}
