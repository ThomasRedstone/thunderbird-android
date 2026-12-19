package net.thunderbird.feature.mail.message.list.ui.component

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import kotlin.test.Test
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListDateTimeFormat
import net.thunderbird.core.preference.display.visualSettings.message.list.UiDensity
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.message.list.preferences.MessageListPreferences
import net.thunderbird.feature.mail.message.list.ui.component.organism.MESSAGE_LIST_SELECTION_ALL_TEST_TAG
import net.thunderbird.feature.mail.message.list.ui.component.organism.MESSAGE_LIST_SELECTION_ARCHIVE_TEST_TAG
import net.thunderbird.feature.mail.message.list.ui.component.organism.MESSAGE_LIST_SELECTION_DELETE_TEST_TAG
import net.thunderbird.feature.mail.message.list.ui.component.organism.MESSAGE_LIST_SELECTION_EXIT_TEST_TAG
import net.thunderbird.feature.mail.message.list.ui.component.organism.MESSAGE_LIST_SELECTION_MOVE_TEST_TAG
import net.thunderbird.feature.mail.message.list.ui.component.organism.MESSAGE_LIST_SELECTION_READ_TEST_TAG
import net.thunderbird.feature.mail.message.list.ui.component.organism.MESSAGE_LIST_SELECTION_STAR_TEST_TAG
import net.thunderbird.feature.mail.message.list.ui.component.organism.MessageListSelectionAction
import net.thunderbird.feature.mail.message.list.ui.component.organism.MessageListSelectionBar
import net.thunderbird.feature.mail.message.list.ui.component.organism.markAsReadTarget
import net.thunderbird.feature.mail.message.list.ui.component.organism.selectedMessages
import net.thunderbird.feature.mail.message.list.ui.component.organism.selectionActionEvent
import net.thunderbird.feature.mail.message.list.ui.component.organism.starTarget
import net.thunderbird.feature.mail.message.list.ui.event.MessageItemEvent
import net.thunderbird.feature.mail.message.list.ui.event.MessageListEvent
import net.thunderbird.feature.mail.message.list.ui.event.RefileEvent
import net.thunderbird.feature.mail.message.list.ui.state.Account
import net.thunderbird.feature.mail.message.list.ui.state.ComposedAddressUi
import net.thunderbird.feature.mail.message.list.ui.state.MessageItemUi
import net.thunderbird.feature.mail.message.list.ui.state.MessageListMetadata
import net.thunderbird.feature.mail.message.list.ui.state.MessageListState

class MessageListSelectionBarTest : ComposeUiTestHarness() {
    private val account = Account(AccountIdFactory.create(), Color.Blue)
    private val read = item("a", MessageItemUi.State.Read, starred = true, selected = true)
    private val unread = item("b", MessageItemUi.State.Unread, starred = false, selected = true)
    private val other = item("c", MessageItemUi.State.Unread, starred = false, selected = false)

    @Test
    fun `selected messages keep list order and skip unselected`() {
        assertThat(state(read, other, unread).selectedMessages()).isEqualTo(listOf(read, unread))
    }

    @Test
    fun `read and star targets follow thunderbird toggles`() {
        assertThat(listOf(read).markAsReadTarget()).isEqualTo(false)
        assertThat(listOf(read, unread).markAsReadTarget()).isEqualTo(true)
        assertThat(listOf(read).starTarget()).isEqualTo(false)
        assertThat(listOf(read, unread).starTarget()).isEqualTo(true)
    }

    @Test
    fun `refile actions need a selection`() {
        assertThat(selectionActionEvent(MessageListSelectionAction.Delete, emptyList())).isNull()
        assertThat(selectionActionEvent(MessageListSelectionAction.Delete, listOf(read)))
            .isEqualTo(RefileEvent.DeleteMessages(listOf(read)))
        assertThat(selectionActionEvent(MessageListSelectionAction.Archive, listOf(read)))
            .isEqualTo(RefileEvent.ArchiveMessages(listOf(read)))
        assertThat(selectionActionEvent(MessageListSelectionAction.Spam, listOf(read)))
            .isEqualTo(RefileEvent.SpamMessages(listOf(read)))
    }

    @Test
    fun `bar dispatches selection events for the selected messages`() = runComposeTest {
        val events = mutableListOf<MessageListEvent>()
        setContent {
            ThunderbirdBoltTheme {
                MessageListSelectionBar(
                    state = state(read, other, unread),
                    dispatchEvent = events::add,
                    available = persistentSetOf(MessageListSelectionAction.Delete, MessageListSelectionAction.Archive),
                )
            }
        }
        listOf(
            MESSAGE_LIST_SELECTION_EXIT_TEST_TAG,
            MESSAGE_LIST_SELECTION_ALL_TEST_TAG,
            MESSAGE_LIST_SELECTION_READ_TEST_TAG,
            MESSAGE_LIST_SELECTION_STAR_TEST_TAG,
            MESSAGE_LIST_SELECTION_ARCHIVE_TEST_TAG,
            MESSAGE_LIST_SELECTION_DELETE_TEST_TAG,
        ).forEach { tag -> onNodeWithTag(tag).performClick() }

        assertThat(events).isEqualTo(
            listOf(
                MessageListEvent.ExitSelectionMode,
                MessageItemEvent.SelectAll,
                MessageItemEvent.ToggleReadUnread(listOf(read, unread)),
                MessageItemEvent.ToggleFavourite(listOf(read, unread)),
                RefileEvent.ArchiveMessages(listOf(read, unread)),
                RefileEvent.DeleteMessages(listOf(read, unread)),
            ),
        )
    }

    @Test
    fun `move asks the host for a folder instead of dispatching an event`() = runComposeTest {
        val events = mutableListOf<MessageListEvent>()
        var moves = 0
        assertThat(selectionActionEvent(MessageListSelectionAction.Move, listOf(read))).isNull()
        setContent {
            ThunderbirdBoltTheme {
                MessageListSelectionBar(
                    state = state(read),
                    dispatchEvent = events::add,
                    available = persistentSetOf(MessageListSelectionAction.Move),
                    onMove = { moves++ },
                )
            }
        }
        onNodeWithTag(MESSAGE_LIST_SELECTION_MOVE_TEST_TAG).performClick()
        assertThat(moves).isEqualTo(1)
        assertThat(events).isEqualTo(emptyList())
    }

    @Test
    fun `bar hides delete and archive unless the host offers them`() = runComposeTest {
        setContent {
            ThunderbirdBoltTheme {
                MessageListSelectionBar(state = state(read), dispatchEvent = {})
            }
        }
        onNodeWithTag(MESSAGE_LIST_SELECTION_DELETE_TEST_TAG).assertDoesNotExist()
        onNodeWithTag(MESSAGE_LIST_SELECTION_ARCHIVE_TEST_TAG).assertDoesNotExist()
        onNodeWithTag(MESSAGE_LIST_SELECTION_READ_TEST_TAG).assertExists()
        assertThat(state(read)).isInstanceOf<MessageListState.SelectingMessages>()
    }

    private fun state(vararg messages: MessageItemUi) = MessageListState.SelectingMessages(
        metadata = MessageListMetadata(
            folder = null,
            swipeActions = persistentMapOf(),
            sortCriteriaPerAccount = persistentMapOf(),
            isActive = true,
        ),
        preferences = MessageListPreferences(
            density = UiDensity.Default,
            groupConversations = false,
            showCorrespondentNames = true,
            showMessageAvatar = false,
            showFavouriteButton = true,
            senderAboveSubject = true,
            excerptLines = 0,
            dateTimeFormat = MessageListDateTimeFormat.Contextual,
        ),
        messages = persistentListOf(*messages),
    )

    private fun item(id: String, state: MessageItemUi.State, starred: Boolean, selected: Boolean) = MessageItemUi(
        state = state,
        id = id,
        messageReference = id,
        account = account,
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
