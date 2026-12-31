package net.thunderbird.app.ubuntutouch

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import net.thunderbird.app.ubuntutouch.ui.CanonicalMessageListScreen
import net.thunderbird.app.ubuntutouch.ui.LiveMailEvent
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.app.ubuntutouch.ui.SearchResultButton
import net.thunderbird.app.ubuntutouch.ui.canonicalFilings
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.feature.mail.message.list.ui.MessageListContract
import net.thunderbird.feature.mail.message.list.ui.component.FollowNewMessagesAtTop
import net.thunderbird.feature.mail.message.list.ui.event.MessageListEvent
import net.thunderbird.feature.mail.message.list.ui.state.MessageListState

@Composable
internal fun MailMessageRows(
    state: LiveMailState,
    onEvent: (LiveMailEvent) -> Unit,
    messageListRenderer: MessageListContract.MessageListScreenRenderer?,
    canonicalState: MessageListState?,
    onCanonicalEvent: ((MessageListEvent) -> Unit)?,
    modifier: Modifier = Modifier,
    header: @Composable () -> Unit = {},
) {
    // the header moves between the loading, shared and cached lists with its state kept
    val currentHeader by rememberUpdatedState(header)
    val headerSlot = remember { movableContentOf { currentHeader() } }
    val canonical = state.canonicalMessageList()
    if (canonical != null && messageListRenderer != null) {
        val displayState = canonicalState?.takeIf { it.metadata.folder == canonical.metadata.folder }
        if (displayState == null || onCanonicalEvent == null) {
            Column(modifier) {
                headerSlot()
                TextBodyLarge("Loading cached messages…", Modifier.padding(horizontal = 16.dp))
            }
        } else {
            CanonicalMessageListScreen(
                displayState,
                onCanonicalEvent,
                messageListRenderer,
                modifier,
                filings = state.canonicalFilings(),
                onChooseMove = { onEvent(LiveMailEvent.Selection(MailSelectionAction.ChooseMove(it))) },
                onMoveTo = { target ->
                    onEvent(LiveMailEvent.Selection(MailSelectionAction.Refile(RefileKind.MOVE, target)))
                },
                header = headerSlot,
            )
        }
    } else {
        val listState = rememberMailSortViewport(state.sort, state.busy)
        FollowNewMessagesAtTop(listState, state.messages.firstOrNull()?.id)
        Column(modifier) {
            headerSlot()
            LazyColumn(modifier = Modifier.weight(1f).testTag("cached-message-list"), state = listState) {
                items(state.searchHits, key = { listOf(it.account.toString(), it.folder.id, it.message.id) }) { hit ->
                    SearchResultButton(state, hit, onEvent)
                }
                items(state.messages, key = { it.id }) { message ->
                    MailFolderMessageButton(state, message, onEvent)
                }
            }
        }
    }
}
