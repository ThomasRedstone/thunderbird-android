package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import net.thunderbird.app.composition.appCompositionDiModule
import net.thunderbird.app.ubuntutouch.ui.LiveMailEvent
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.app.ubuntutouch.ui.canonicalFilings
import net.thunderbird.app.ubuntutouch.ui.handleCanonicalMessageListEvent
import net.thunderbird.app.ubuntutouch.ui.resolveSwipe
import net.thunderbird.components.core.logging.DefaultLogger
import net.thunderbird.components.core.logging.LogEvent
import net.thunderbird.components.core.logging.LogLevel
import net.thunderbird.components.core.logging.LogSink
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.common.action.SwipeAction
import net.thunderbird.core.common.action.SwipeActions
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.message.list.ui.MessageListContract
import net.thunderbird.feature.mail.message.list.ui.event.MessageItemEvent
import net.thunderbird.feature.mail.message.list.ui.event.MessageListEvent
import net.thunderbird.feature.mail.message.list.ui.event.RefileEvent
import net.thunderbird.feature.mail.message.list.ui.state.MessageItemUi
import net.thunderbird.feature.mail.message.list.ui.state.MessageListState
import org.junit.Test
import org.koin.dsl.koinApplication
import org.koin.dsl.module

@OptIn(ExperimentalCoroutinesApi::class)
class CanonicalMessageListSelectionTest {
    private val account = AccountIdFactory.create()
    private val folder = MailFolder("INBOX", "Inbox")
    private val one = MailMessageKey(account, "INBOX", "one")
    private val two = MailMessageKey(account, "INBOX", "two")

    private fun mailbox(selection: MailSelection = MailSelection()) = LiveMailState(
        accounts = emptyList(),
        account = account,
        folder = folder,
        messages = listOf(
            MailSummary("one", "First", "Alice", unread = true, starred = true),
            MailSummary("two", "Second", "Bob", unread = false, starred = false),
        ),
        selection = selection,
    )

    private fun rows(selection: MailSelection = MailSelection()) =
        checkNotNull(mailbox(selection).canonicalMessageList()).messages

    private fun handle(event: MessageListEvent, mailbox: LiveMailState): List<LiveMailEvent> {
        val events = mutableListOf<LiveMailEvent>()
        handleCanonicalMessageListEvent(event, mailbox, events::add)
        return events
    }

    @Test
    fun `long press enters selection and leaving it clears the journal selection`() = runTest {
        val factory = koinApplication {
            modules(
                appCompositionDiModule,
                module {
                    single<Logger> {
                        DefaultLogger(object : LogSink {
                            override val level = LogLevel.INFO
                            override fun log(event: LogEvent) = error("Unexpected reducer log")
                        })
                    }
                },
            )
        }.koin.get<MessageListContract.StateMachineFactory>()
        val state = MutableStateFlow(mailbox())
        val events = mutableListOf<LiveMailEvent>()
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val testSubject = CanonicalMessageListController(state, events::add, factory, scope)
        advanceUntilIdle()
        val loaded = testSubject.state.value as MessageListState.LoadedMessages
        val folderRef = checkNotNull(loaded.metadata.folder)

        testSubject.event(MessageItemEvent.ToggleSelectMessages(loaded.messages.first()), folderRef)
        advanceUntilIdle()
        val selecting = testSubject.state.value
        assertThat(selecting).isInstanceOf<MessageListState.SelectingMessages>()
        assertThat((selecting as MessageListState.SelectingMessages).messages.map { it.selected })
            .isEqualTo(listOf(true, false))
        assertThat(events).isEqualTo(
            listOf(
                LiveMailEvent.Selection(MailSelectionAction.Start),
                LiveMailEvent.Selection(MailSelectionAction.Toggle(one)),
            ),
        )

        testSubject.event(MessageListEvent.ExitSelectionMode, folderRef)
        advanceUntilIdle()
        val exited = testSubject.state.value
        assertThat(exited).isInstanceOf<MessageListState.LoadedMessages>()
        assertThat((exited as MessageListState.LoadedMessages).messages.map { it.selected })
            .isEqualTo(listOf(false, false))
        assertThat(events.last()).isEqualTo(LiveMailEvent.Selection(MailSelectionAction.Clear))
        testSubject.close()
    }

    @Test
    fun `toolbar mark read on a mixed selection becomes one journal entry for all selected`() {
        val selection = MailSelection(true, setOf(one, two))
        val selected = rows(selection)

        val result = handle(MessageItemEvent.ToggleReadUnread(selected), mailbox(selection))

        assertThat(result).isEqualTo(listOf(LiveMailEvent.Selection(MailSelectionAction.ApplyFlag(Flag.SEEN, true))))
    }

    @Test
    fun `toolbar mark unread when every selected message is read`() {
        val selection = MailSelection(true, setOf(two))
        val selected = rows(selection).filter { it.selected }

        val result = handle(MessageItemEvent.ToggleReadUnread(selected), mailbox(selection))

        assertThat(result).isEqualTo(listOf(LiveMailEvent.Selection(MailSelectionAction.ApplyFlag(Flag.SEEN, false))))
    }

    @Test
    fun `toolbar star removes the star only when all selected are starred`() {
        val starred = MailSelection(true, setOf(one))
        val both = MailSelection(true, setOf(one, two))

        assertThat(handle(MessageItemEvent.ToggleFavourite(rows(starred).filter { it.selected }), mailbox(starred)))
            .isEqualTo(listOf(LiveMailEvent.Selection(MailSelectionAction.ApplyFlag(Flag.FLAGGED, false))))
        assertThat(handle(MessageItemEvent.ToggleFavourite(rows(both).filter { it.selected }), mailbox(both)))
            .isEqualTo(listOf(LiveMailEvent.Selection(MailSelectionAction.ApplyFlag(Flag.FLAGGED, true))))
    }

    @Test
    fun `row action while selecting a different set is ignored`() {
        val selection = MailSelection(true, setOf(one, two))
        val onlyOne = rows(selection).take(1)

        assertThat(handle(MessageItemEvent.ToggleFavourite(onlyOne), mailbox(selection))).isEqualTo(emptyList())
    }

    @Test
    fun `no bulk write while the mailbox is busy`() {
        val selection = MailSelection(true, setOf(one))

        val result = handle(
            MessageItemEvent.ToggleReadUnread(rows(selection).filter { it.selected }),
            mailbox(selection).copy(busy = true),
        )

        assertThat(result).isEqualTo(emptyList())
    }

    @Test
    fun `swipe read selects the row then records the flag change`() {
        val message = rows().first()

        val result = handle(MessageItemEvent.OnSwipeMessage(message, SwipeAction.ToggleRead), mailbox())

        assertThat(result).isEqualTo(
            listOf(
                LiveMailEvent.Selection(MailSelectionAction.Start),
                LiveMailEvent.Selection(MailSelectionAction.Toggle(one)),
                LiveMailEvent.Selection(MailSelectionAction.ApplyFlag(Flag.SEEN, true)),
            ),
        )
    }

    @Test
    fun `swipe star on a starred row removes the star`() {
        val message = rows().first()

        val result = handle(MessageItemEvent.OnSwipeMessage(message, SwipeAction.ToggleStar), mailbox())

        assertThat(result.last()).isEqualTo(LiveMailEvent.Selection(MailSelectionAction.ApplyFlag(Flag.FLAGGED, false)))
    }

    @Test
    fun `swipe to select is the same event as a long press and unsupported swipes do nothing`() {
        val message: MessageItemUi = rows().first()

        assertThat(MessageItemEvent.OnSwipeMessage(message, SwipeAction.ToggleSelection).resolveSwipe())
            .isEqualTo(MessageItemEvent.ToggleSelectMessages(message))
        assertThat(handle(MessageItemEvent.OnSwipeMessage(message, SwipeAction.Delete), mailbox()))
            .isEqualTo(emptyList())
    }

    @Test
    fun `swipe actions are thunderbird defaults limited to what the journal performs`() {
        assertThat(utSwipeActions(account)).isEqualTo(SwipeActions(SwipeAction.ToggleRead, SwipeAction.ToggleSelection))
        assertThat(utSwipeActions(account, SwipeActions(SwipeAction.Archive, SwipeAction.Delete)))
            .isEqualTo(SwipeActions(SwipeAction.None, SwipeAction.None))
        assertThat(utSwipeActions(account, SwipeActions(SwipeAction.ToggleStar, SwipeAction.Move)))
            .isEqualTo(SwipeActions(SwipeAction.ToggleStar, SwipeAction.None))
        assertThat(checkNotNull(mailbox().canonicalMessageList()).metadata.swipeActions[account])
            .isEqualTo(SwipeActions(SwipeAction.ToggleRead, SwipeAction.ToggleSelection))
    }

    private fun filing(selection: MailSelection = MailSelection()) = mailbox(selection).copy(
        folders = listOf(folder, MailFolder("Archive", "Archive"), MailFolder("Trash", "Trash")),
        archiveFolder = "Archive",
        trashFolder = "Trash",
    )

    @Test
    fun `toolbar delete and archive file the selection and swipes select their row first`() {
        val selected = MailSelection(true, setOf(one, two))
        val all = checkNotNull(filing(selected).canonicalMessageList()).messages

        assertThat(handle(RefileEvent.DeleteMessages(all), filing(selected))).isEqualTo(
            listOf(LiveMailEvent.Selection(MailSelectionAction.Refile(RefileKind.DELETE))),
        )
        assertThat(handle(RefileEvent.ArchiveMessages(all), filing(selected))).isEqualTo(
            listOf(LiveMailEvent.Selection(MailSelectionAction.Refile(RefileKind.ARCHIVE))),
        )
        val row = rows().first()
        assertThat(handle(MessageItemEvent.OnSwipeMessage(row, SwipeAction.Archive), filing())).isEqualTo(
            listOf(
                LiveMailEvent.Selection(MailSelectionAction.Start),
                LiveMailEvent.Selection(MailSelectionAction.Toggle(one)),
                LiveMailEvent.Selection(MailSelectionAction.Refile(RefileKind.ARCHIVE)),
            ),
        )
        assertThat(handle(MessageItemEvent.OnSwipeMessage(row, SwipeAction.Move), filing())).isEqualTo(
            listOf(
                LiveMailEvent.Selection(MailSelectionAction.Start),
                LiveMailEvent.Selection(MailSelectionAction.Toggle(one)),
                LiveMailEvent.Selection(MailSelectionAction.ChooseMove(true)),
            ),
        )
        // Without a Trash or Archive folder nothing is selected or filed.
        assertThat(handle(MessageItemEvent.OnSwipeMessage(row, SwipeAction.Delete), mailbox())).isEqualTo(emptyList())
        assertThat(handle(RefileEvent.ArchiveMessages(all), mailbox(selected))).isEqualTo(emptyList())
    }

    @Test
    fun `swipe filings follow the folder the account has`() {
        val swipes = SwipeActions(SwipeAction.Archive, SwipeAction.Delete)
        assertThat(utSwipeActions(account, swipes, UtSwipeFilings(archive = true, delete = true)))
            .isEqualTo(swipes)
        assertThat(utSwipeActions(account, swipes, UtSwipeFilings(delete = true)))
            .isEqualTo(SwipeActions(SwipeAction.None, SwipeAction.Delete))
        assertThat(
            utSwipeActions(account, SwipeActions(SwipeAction.Move, SwipeAction.Spam), UtSwipeFilings(move = true)),
        )
            .isEqualTo(SwipeActions(SwipeAction.Move, SwipeAction.None))
        val shown = checkNotNull(filing().canonicalMessageList()).metadata.swipeActions[account]
        assertThat(shown).isEqualTo(SwipeActions(SwipeAction.ToggleRead, SwipeAction.ToggleSelection))
        // Inside Trash, delete is not offered; Archive still is.
        val inTrash = filing().copy(folder = MailFolder("Trash", "Trash"))
        assertThat(inTrash.canonicalFilings().delete).isEqualTo(false)
        assertThat(inTrash.canonicalFilings().archive).isEqualTo(true)
    }

    @Test
    fun `refile needs a selection from one folder and a different target`() {
        val selected = filing(MailSelection(true, setOf(one)))
        assertThat(selected.canRefile(MailSelectionAction.Refile(RefileKind.DELETE))).isEqualTo(true)
        assertThat(selected.canRefile(MailSelectionAction.Refile(RefileKind.MOVE, "Archive"))).isEqualTo(true)
        assertThat(
            selected.canRefile(MailSelectionAction.Refile(RefileKind.MOVE, "Inbox-not-a-folder")),
        ).isEqualTo(false)
        assertThat(selected.canRefile(MailSelectionAction.Refile(RefileKind.MOVE, "INBOX"))).isEqualTo(false)
        assertThat(filing().canRefile(MailSelectionAction.Refile(RefileKind.DELETE))).isEqualTo(false)
        assertThat(mailbox(MailSelection(true, setOf(one))).canRefile(MailSelectionAction.Refile(RefileKind.DELETE)))
            .isEqualTo(false)
        // The move picker only opens for a non-empty selection and closes with it.
        assertThat(
            filing(MailSelection(true, setOf(one))).updateSelection(MailSelectionAction.ChooseMove(true)).selection,
        )
            .isEqualTo(MailSelection(true, setOf(one), choosingMove = true))
        assertThat(
            filing(MailSelection(true)).updateSelection(MailSelectionAction.ChooseMove(true)).selection.choosingMove,
        )
            .isEqualTo(false)
    }
}
