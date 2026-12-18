package net.thunderbird.app.ubuntutouch.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import net.thunderbird.app.ubuntutouch.MailFolder
import net.thunderbird.app.ubuntutouch.MailMessageKey
import net.thunderbird.app.ubuntutouch.MailSelection
import net.thunderbird.app.ubuntutouch.MailSelectionAction
import net.thunderbird.app.ubuntutouch.MailSummary
import net.thunderbird.app.ubuntutouch.canonicalMessageList
import net.thunderbird.app.ubuntutouch.settings.UtMessageListSettings
import net.thunderbird.core.common.action.SwipeAction
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.message.list.preferences.ActionRequiringUserConfirmation
import net.thunderbird.feature.mail.message.list.ui.confirmation.pendingDeleteConfirmation
import net.thunderbird.feature.mail.message.list.ui.event.MessageItemEvent
import net.thunderbird.feature.mail.message.list.ui.state.MessageItemUi
import org.junit.Test

class CanonicalMessageListThreadsTest {
    private val account = AccountIdFactory.create()
    private val folder = MailFolder("INBOX", "Inbox")
    private val grouped = UtMessageListSettings(groupConversations = true)

    private val mailbox = LiveMailState(
        accounts = emptyList(),
        account = account,
        folder = folder,
        messages = listOf(
            MailSummary("a2", "Re: Plan", "Alice", unread = false, effectiveDate = 300, threadRoot = 1L),
            MailSummary("solo", "Lunch", "Bob", unread = false, effectiveDate = 250),
            MailSummary("a1", "Plan", "Bob", unread = true, starred = true, effectiveDate = 200, threadRoot = 1L),
            MailSummary("b1", "Other", "Carol", unread = false, effectiveDate = 100, threadRoot = 2L),
        ),
    )

    private fun key(uid: String) = MailMessageKey(account, folder.id, uid)

    private fun rows(state: LiveMailState = mailbox, options: UtMessageListSettings = grouped) =
        checkNotNull(state.canonicalMessageList(options)).messages

    @Test
    fun `grouping off lists every message without a count`() {
        val result = rows(options = UtMessageListSettings(groupConversations = false))

        assertThat(result.map { it.id }).isEqualTo(listOf("a2", "solo", "a1", "b1"))
        assertThat(result.map { it.threadCount }).isEqualTo(listOf(0, 0, 0, 0))
    }

    @Test
    fun `grouping on is Thunderbird's default`() {
        assertThat(UtMessageListSettings().groupConversations).isTrue()
    }

    @Test
    fun `grouping collapses a conversation to its newest message with the count and merged flags`() {
        val result = rows()

        assertThat(result.map { it.id }).isEqualTo(listOf("a2", "solo", "b1"))
        assertThat(result.map { it.threadCount }).isEqualTo(listOf(2, 0, 0))
        val thread = result.first()
        assertThat(thread.subject).isEqualTo("Re: Plan")
        assertThat(thread.state).isEqualTo(MessageItemUi.State.Unread)
        assertThat(thread.starred).isEqualTo(true)
    }

    @Test
    fun `a thread row is selected only when every message of it is`() {
        val some = mailbox.copy(selection = MailSelection(true, setOf(key("a2"))))
        val all = mailbox.copy(selection = MailSelection(true, setOf(key("a2"), key("a1"))))

        assertThat(rows(some).first().selected).isEqualTo(false)
        assertThat(rows(all).first().selected).isEqualTo(true)
    }

    @Test
    fun `an open thread lists its messages flat`() {
        val result = rows(mailbox.copy(thread = 1L))

        assertThat(result.map { it.id }).isEqualTo(listOf("a2", "a1"))
        assertThat(result.map { it.threadCount }).isEqualTo(listOf(0, 0))
    }

    @Test
    fun `clicking a thread row opens the thread and a single row opens the message`() {
        val actual = mutableListOf<LiveMailEvent>()
        val (thread, solo) = rows().let { it[0] to it[1] }

        handleCanonicalMessageListEvent(MessageItemEvent.OnMessageClick(thread), mailbox, actual::add)
        handleCanonicalMessageListEvent(MessageItemEvent.OnMessageClick(solo), mailbox, actual::add)

        assertThat(actual).isEqualTo(listOf(LiveMailEvent.OpenThread(1L), LiveMailEvent.OpenMessage("solo")))
    }

    @Test
    fun `a flag action on a thread row reaches every message of the thread`() {
        val actual = mutableListOf<LiveMailEvent>()

        handleCanonicalMessageListEvent(MessageItemEvent.ToggleFavourite(rows().first()), mailbox, actual::add)

        assertThat(actual).isEqualTo(
            listOf(
                LiveMailEvent.Selection(MailSelectionAction.Start),
                LiveMailEvent.Selection(MailSelectionAction.Toggle(key("a2"))),
                LiveMailEvent.Selection(MailSelectionAction.Toggle(key("a1"))),
                LiveMailEvent.Selection(MailSelectionAction.ApplyFlag(Flag.FLAGGED, false)),
            ),
        )
    }

    @Test
    fun `selecting a thread row selects and then deselects all its messages`() {
        val actual = mutableListOf<LiveMailEvent>()
        val half = mailbox.copy(selection = MailSelection(true, setOf(key("a2"))))
        val full = mailbox.copy(selection = MailSelection(true, setOf(key("a2"), key("a1"))))
        val thread = rows().first()

        handleCanonicalMessageListEvent(MessageItemEvent.ToggleSelectMessages(thread), half, actual::add)
        handleCanonicalMessageListEvent(MessageItemEvent.ToggleSelectMessages(thread), full, actual::add)

        assertThat(actual).isEqualTo(
            listOf(
                LiveMailEvent.Selection(MailSelectionAction.Toggle(key("a1"))),
                LiveMailEvent.Selection(MailSelectionAction.Toggle(key("a2"))),
                LiveMailEvent.Selection(MailSelectionAction.Toggle(key("a1"))),
            ),
        )
    }

    @Test
    fun `the delete confirmation follows the confirm delete settings`() {
        fun confirms(options: UtMessageListSettings, row: MessageItemUi): Boolean {
            val preferences = checkNotNull(mailbox.canonicalMessageList(options)).preferences
            return pendingDeleteConfirmation(MessageItemEvent.OnSwipeMessage(row, SwipeAction.Delete), preferences) !=
                null
        }
        val plain = rows()[1]
        val starred = rows()[0]

        assertThat(confirms(UtMessageListSettings(), plain)).isEqualTo(false)
        assertThat(confirms(UtMessageListSettings(confirmDelete = true), plain)).isEqualTo(true)
        assertThat(confirms(UtMessageListSettings(confirmDeleteStarred = true), plain)).isEqualTo(false)
        assertThat(confirms(UtMessageListSettings(confirmDeleteStarred = true), starred)).isEqualTo(true)
        // The other confirmations keep Thunderbird's defaults; starred deletes are not asked unless chosen.
        val asked = checkNotNull(mailbox.canonicalMessageList(UtMessageListSettings(confirmDelete = true)))
            .preferences.actionRequiringUserConfirmation
        assertThat(ActionRequiringUserConfirmation.Delete in asked).isEqualTo(true)
        assertThat(ActionRequiringUserConfirmation.DeleteStarred in asked).isEqualTo(false)
    }
}
