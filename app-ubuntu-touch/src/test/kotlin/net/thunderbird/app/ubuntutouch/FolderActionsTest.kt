package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import net.thunderbird.app.ubuntutouch.settings.UtMessageListSettings
import net.thunderbird.app.ubuntutouch.ui.LiveMailEvent
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.app.ubuntutouch.ui.canonicalFilings
import net.thunderbird.app.ubuntutouch.ui.handleCanonicalMessageListEvent
import net.thunderbird.core.common.action.SwipeAction
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.message.list.ui.component.organism.MessageListSelectionAction
import net.thunderbird.feature.mail.message.list.ui.confirmation.EmptyFolderKind
import net.thunderbird.feature.mail.message.list.ui.confirmation.pendingSpamConfirmation
import net.thunderbird.feature.mail.message.list.ui.event.MessageItemEvent
import net.thunderbird.feature.mail.message.list.ui.event.MessageListEvent
import net.thunderbird.feature.mail.message.list.ui.event.RefileEvent
import org.junit.Test

class FolderActionsTest {
    private val account = AccountIdFactory.create()
    private val inbox = MailFolder("INBOX", "Inbox")
    private val trash = MailFolder("Trash", "Trash")
    private val junk = MailFolder("Junk", "Junk")

    private fun mailbox(
        open: MailFolder = inbox,
        spamFolder: String? = "Junk",
        unread: Boolean = true,
        selection: MailSelection = MailSelection(),
    ) = LiveMailState(
        accounts = emptyList(),
        account = account,
        folder = open,
        folders = listOf(inbox, trash, junk),
        trashFolder = "Trash",
        spamFolder = spamFolder,
        messages = listOf(MailSummary("one", "First", "Alice", unread = unread)),
        selection = selection,
    )

    private fun handle(event: MessageListEvent, mailbox: LiveMailState): List<LiveMailEvent> {
        val events = mutableListOf<LiveMailEvent>()
        handleCanonicalMessageListEvent(event, mailbox, events::add)
        return events
    }

    private fun rows(mailbox: LiveMailState) = checkNotNull(mailbox.canonicalMessageList()).messages

    @Test
    fun `empty is offered only inside the Trash and Spam folders`() {
        assertThat(mailbox(trash).folderActions().empty).isEqualTo(EmptyFolderKind.Trash)
        assertThat(mailbox(junk).folderActions().empty).isEqualTo(EmptyFolderKind.Spam)
        assertThat(mailbox(inbox).folderActions().empty).isNull()
        assertThat(mailbox(MailFolder("Archive", "Archive")).folderActions().empty).isNull()
        // A role the account has not set never matches.
        assertThat(mailbox(junk, spamFolder = null).folderActions().empty).isNull()
    }

    @Test
    fun `empty is not offered while searching, reading a message or before the folder is synced`() {
        assertThat(mailbox(trash).copy(searchScope = CachedSearchScope.ACCOUNT).folderActions().empty).isNull()
        assertThat(mailbox(trash).copy(query = "needle").folderActions().empty).isNull()
        assertThat(mailbox(trash).copy(moveBlocked = setOf("Trash")).folderActions().empty).isNull()
        assertThat(mailbox(trash).copy(searchScope = CachedSearchScope.UNIFIED_INBOX).folderActions().empty).isNull()
    }

    @Test
    fun `empty folder only runs where it is offered`() {
        assertThat(mailbox(trash).emptyKind()).isEqualTo(EmptyFolderKind.Trash)
        assertThat(mailbox(inbox).emptyKind()).isNull()
    }

    @Test
    fun `mark all read needs an unread message in the open folder list`() {
        assertThat(mailbox().folderActions().markAllRead).isEqualTo(true)
        assertThat(mailbox(unread = false).folderActions().markAllRead).isEqualTo(false)
        assertThat(mailbox().copy(searchScope = CachedSearchScope.ALL_ACCOUNTS).canMarkAllRead()).isEqualTo(false)
    }

    @Test
    fun `spam is hidden without a Spam folder and inside it`() {
        assertThat(mailbox().canonicalFilings().spam).isEqualTo(true)
        assertThat(mailbox(spamFolder = null).canonicalFilings().spam).isEqualTo(false)
        assertThat(mailbox(junk).canonicalFilings().spam).isEqualTo(false)
        // A Spam folder this connection has not synced cannot take a message yet.
        assertThat(mailbox().copy(moveBlocked = setOf("Junk")).canonicalFilings().spam).isEqualTo(false)
        assertThat(mailbox().canonicalFilings().actions().contains(MessageListSelectionAction.Spam)).isEqualTo(true)
        assertThat(mailbox(spamFolder = null).canonicalFilings().actions().contains(MessageListSelectionAction.Spam))
            .isEqualTo(false)
    }

    @Test
    fun `reporting spam files the selection into the Spam folder and does nothing without one`() {
        val selected = MailSelection(true, setOf(MailMessageKey(account, "INBOX", "one")))
        val withSpam = mailbox(selection = selected)
        assertThat(handle(RefileEvent.SpamMessages(rows(withSpam)), withSpam)).isEqualTo(
            listOf(LiveMailEvent.Selection(MailSelectionAction.Refile(RefileKind.SPAM))),
        )
        val without = mailbox(spamFolder = null, selection = selected)
        assertThat(handle(RefileEvent.SpamMessages(rows(without)), without)).isEqualTo(emptyList())
        val inSpam = mailbox(junk, selection = selected.copy(keys = setOf(MailMessageKey(account, "Junk", "one"))))
        assertThat(handle(RefileEvent.SpamMessages(rows(inSpam)), inSpam)).isEqualTo(emptyList())
    }

    @Test
    fun `a single message is reported by swipe through the same journal`() {
        val box = mailbox()
        val row = rows(box).single()
        assertThat(handle(MessageItemEvent.OnSwipeMessage(row, SwipeAction.Spam), box)).isEqualTo(
            listOf(
                LiveMailEvent.Selection(MailSelectionAction.Start),
                LiveMailEvent.Selection(MailSelectionAction.Toggle(MailMessageKey(account, "INBOX", "one"))),
                LiveMailEvent.Selection(MailSelectionAction.Refile(RefileKind.SPAM)),
            ),
        )
        assertThat(handle(MessageItemEvent.OnSwipeMessage(row, SwipeAction.Spam), mailbox(spamFolder = null)))
            .isEqualTo(emptyList())
    }

    @Test
    fun `the spam target is the Spam folder only while it can take messages`() {
        val action = MailSelectionAction.Refile(RefileKind.SPAM)
        assertThat(mailbox().refileTarget(action)).isEqualTo("Junk")
        assertThat(mailbox(spamFolder = null).refileTarget(action)).isNull()
        assertThat(mailbox().copy(moveBlocked = setOf("Junk")).refileTarget(action)).isNull()
    }

    @Test
    fun `the spam prompt is shown or skipped by the setting`() {
        val box = mailbox()
        val spam = RefileEvent.SpamMessages(rows(box))
        val on = checkNotNull(box.canonicalMessageList(UtMessageListSettings(confirmSpam = true))).preferences
        val off = checkNotNull(box.canonicalMessageList(UtMessageListSettings(confirmSpam = false))).preferences
        assertThat(pendingSpamConfirmation(spam, on)?.size).isEqualTo(1)
        assertThat(pendingSpamConfirmation(spam, off)).isNull()
        // Thunderbird's default is not to ask for spam.
        assertThat(pendingSpamConfirmation(spam, checkNotNull(box.canonicalMessageList()).preferences)).isNull()
    }

    @Test
    fun `the mark all read prompt follows its setting and emptying always asks`() {
        val box = mailbox()
        val on = checkNotNull(box.canonicalMessageList(UtMessageListSettings(confirmMarkAllRead = true))).preferences
        val off = checkNotNull(box.canonicalMessageList(UtMessageListSettings(confirmMarkAllRead = false))).preferences
        assertThat(FolderActionRequest.MarkAllRead.needsConfirmation(on)).isEqualTo(true)
        assertThat(FolderActionRequest.MarkAllRead.needsConfirmation(off)).isEqualTo(false)
        // Thunderbird's default is to ask.
        assertThat(
            FolderActionRequest.MarkAllRead.needsConfirmation(checkNotNull(box.canonicalMessageList()).preferences),
        )
            .isEqualTo(true)
        assertThat(FolderActionRequest.EmptyTrash.needsConfirmation(off)).isEqualTo(true)
        assertThat(FolderActionRequest.EmptySpam.needsConfirmation(off)).isEqualTo(true)
        assertThat(FolderActionRequest.EmptyTrash.event()).isEqualTo(LiveMailEvent.EmptyFolder)
        assertThat(FolderActionRequest.MarkAllRead.event()).isEqualTo(LiveMailEvent.MarkAllRead)
    }
}
