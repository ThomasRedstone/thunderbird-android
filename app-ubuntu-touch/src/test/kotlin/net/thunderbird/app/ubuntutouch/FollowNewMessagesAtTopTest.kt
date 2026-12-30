package net.thunderbird.app.ubuntutouch

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isEqualTo
import net.thunderbird.feature.mail.message.list.ui.component.FollowNewMessagesAtTop
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class FollowNewMessagesAtTopTest {
    @Test
    fun `a list at its top shows a row inserted above the first`() {
        assertThat(firstVisibleAfterInsert(scrolledTo = 0)).isEqualTo("new")
    }

    @Test
    fun `a scrolled list keeps the row being looked at`() {
        assertThat(firstVisibleAfterInsert(scrolledTo = 5)).isEqualTo("row 5")
    }

    private fun firstVisibleAfterInsert(scrolledTo: Int): Any? {
        val rows = mutableStateOf(List(ROWS) { "row $it" })
        val listState = LazyListState(firstVisibleItemIndex = scrolledTo)
        var first: Any? = null
        runComposeUiTest {
            setContent {
                FollowNewMessagesAtTop(listState, rows.value.firstOrNull())
                LazyColumn(Modifier.height(100.dp), state = listState) {
                    items(rows.value, key = { it }) { BasicText(it, Modifier.height(20.dp)) }
                }
            }
            waitForIdle()
            rows.value = listOf("new") + rows.value
            waitForIdle()
            first = listState.layoutInfo.visibleItemsInfo.first().key
        }
        return first
    }

    private companion object {
        const val ROWS = 30
    }
}
