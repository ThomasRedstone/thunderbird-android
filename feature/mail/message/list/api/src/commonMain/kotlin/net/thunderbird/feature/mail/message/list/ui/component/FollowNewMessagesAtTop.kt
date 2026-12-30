package net.thunderbird.feature.mail.message.list.ui.component

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot

/**
 * Keeps a list resting at its very top showing its top when rows are inserted above the first one. Call beside the
 * list, with [firstKey] the key of its first row. A list scrolled anywhere else, or being scrolled, keeps its
 * position.
 */
@Composable
fun FollowNewMessagesAtTop(listState: LazyListState, firstKey: Any?) {
    // In composition, so the request is in place before the new rows are first measured.
    remember(listState, firstKey) {
        Snapshot.withoutReadObservation {
            val atTop = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
            if (atTop && !listState.isScrollInProgress) listState.requestScrollToItem(0)
        }
    }
}
