package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_action_remote_search
import net.thunderbird.app.ubuntutouch.resources.ut_remote_search_error
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import org.jetbrains.compose.resources.stringResource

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
