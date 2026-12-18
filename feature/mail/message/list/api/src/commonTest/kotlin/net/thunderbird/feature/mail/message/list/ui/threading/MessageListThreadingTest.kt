package net.thunderbird.feature.mail.message.list.ui.threading

import androidx.compose.ui.graphics.Color
import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlin.test.Test
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.message.list.ui.state.Account
import net.thunderbird.feature.mail.message.list.ui.state.ComposedAddressUi
import net.thunderbird.feature.mail.message.list.ui.state.MessageItemUi

class MessageListThreadingTest {
    private data class Row(val id: String, val thread: Long?, val date: Long)

    private val rows = listOf(
        Row("a2", thread = 1, date = 50),
        Row("solo", thread = null, date = 40),
        Row("b1", thread = 2, date = 30),
        Row("a1", thread = 1, date = 20),
        Row("b0", thread = 2, date = 10),
        Row("a0", thread = 1, date = 5),
    )

    private fun group(list: List<Row>) = list.groupedByThread({ it.thread }, { candidate, current ->
        candidate.date > current.date
    })

    @Test
    fun `threads collapse to one row at their first position with the newest as representative`() {
        val grouped = group(rows)
        assertThat(grouped.map { it.representative.id }).isEqualTo(listOf("a2", "solo", "b1"))
        assertThat(grouped.map { it.count }).isEqualTo(listOf(3, 1, 2))
        assertThat(grouped[0].members.map { it.id }).isEqualTo(listOf("a2", "a1", "a0"))
    }

    @Test
    fun `the newest message represents the thread even when it is not first in the list`() {
        val oldestFirst = rows.sortedBy { it.date }
        val grouped = group(oldestFirst)
        assertThat(grouped.map { it.representative.id }).isEqualTo(listOf("a2", "b1", "solo"))
    }

    @Test
    fun `messages without a thread id never merge`() {
        val grouped = group(listOf(Row("x", null, 1), Row("y", null, 2), Row("z", 0, 3), Row("w", 0, 4)))
        assertThat(grouped.map { it.count }).isEqualTo(listOf(1, 1, 1, 1))
    }

    @Test
    fun `thread row is unread and starred when any member is, and counts members`() {
        val read = item("r", MessageItemUi.State.Read, starred = false, selected = true)
        val unread = item("u", MessageItemUi.State.Unread, starred = true, selected = true)
        val row = threadRow(read, listOf(read, unread))
        assertThat(row.state).isEqualTo(MessageItemUi.State.Unread)
        assertThat(row.starred).isEqualTo(true)
        assertThat(row.threadCount).isEqualTo(2)
        assertThat(row.selected).isEqualTo(true)
        assertThat(threadRow(read, listOf(read, item("q", MessageItemUi.State.Read, false, false))).selected)
            .isEqualTo(false)
    }

    @Test
    fun `a thread of one keeps its row and a zero count`() {
        val only = item("o", MessageItemUi.State.Read, starred = false, selected = false)
        assertThat(threadRow(only, listOf(only))).isEqualTo(only)
    }

    private fun item(id: String, state: MessageItemUi.State, starred: Boolean, selected: Boolean) = MessageItemUi(
        state = state,
        id = id,
        messageReference = id,
        account = Account(AccountIdFactory.create(), Color.Blue),
        senders = ComposedAddressUi("Sender"),
        subject = "Subject $id",
        excerpt = "",
        formattedReceivedAt = "",
        hasAttachments = false,
        starred = starred,
        encrypted = false,
        answered = false,
        forwarded = false,
        selected = selected,
    )
}
