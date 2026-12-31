package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import net.thunderbird.app.ubuntutouch.MailMessageRows
import net.thunderbird.feature.mail.message.list.ui.MessageListContract
import net.thunderbird.feature.mail.message.list.ui.event.MessageListEvent
import net.thunderbird.feature.mail.message.list.ui.state.MessageListState

/** The app bar, or what stands in its place: the search bar, the results bar or the selection bar. */
@Composable
internal fun MailListTopBar(
    bar: ListBar,
    state: LiveMailState,
    openNavigation: (() -> Unit)?,
    onCompose: (() -> Unit)?,
    menu: ImmutableList<MailMenuEntry>,
    onSearchEnd: () -> Unit,
    listActions: (@Composable RowScope.() -> Unit)?,
    onEvent: (LiveMailEvent) -> Unit,
) {
    when (bar) {
        ListBar.Hidden -> Unit

        ListBar.Selection -> MailSelectionTopBar(state, onEvent)

        ListBar.Search -> MailSearchBar(
            initial = state.query,
            busy = state.busy,
            onSearch = {
                onSearchEnd()
                onEvent(LiveMailEvent.Search(it))
            },
            onClose = onSearchEnd,
        )

        ListBar.Results ->
            MailSearchResultsBar(onClear = { onEvent(LiveMailEvent.Search("")) }, busy = state.busy) {
                if (listActions != null) Row { listActions() }
            }

        ListBar.App -> MailTopAppBar(state, openNavigation, onCompose, menu, onEvent, listActions)
    }
}

/** The rows start right under the app bar, full width, as in Thunderbird's list. */
@Composable
internal fun MailListPage(
    state: LiveMailState,
    folderList: Boolean,
    messageListRenderer: MessageListContract.MessageListScreenRenderer?,
    canonicalState: MessageListState?,
    onCanonicalEvent: ((MessageListEvent) -> Unit)?,
    header: @Composable () -> Unit,
    onEvent: (LiveMailEvent) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        MailMessageRows(
            state,
            onEvent,
            messageListRenderer,
            canonicalState,
            onCanonicalEvent,
            Modifier.weight(1f),
            header = header,
        )
        // Thunderbird's "Search on server" closes the cached results.
        if (folderList) {
            Column(Modifier.padding(horizontal = 16.dp)) { ServerSearchControls(state, onEvent) }
        }
    }
}

/** What stands in the app bar's place over a list page. */
internal enum class ListBar { Hidden, Selection, Search, Results, App }

internal fun listBar(
    folderList: Boolean,
    canonicalSelecting: Boolean,
    selecting: Boolean,
    searching: Boolean,
    query: String,
) = when {
    canonicalSelecting -> ListBar.Hidden
    !folderList -> ListBar.App
    selecting -> ListBar.Selection
    searching -> ListBar.Search
    query.isNotBlank() -> ListBar.Results
    else -> ListBar.App
}
