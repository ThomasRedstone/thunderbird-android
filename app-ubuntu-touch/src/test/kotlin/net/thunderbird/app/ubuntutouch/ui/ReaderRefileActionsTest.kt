package net.thunderbird.app.ubuntutouch.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import net.thunderbird.app.ubuntutouch.MailContent
import net.thunderbird.app.ubuntutouch.MailFolder
import net.thunderbird.app.ubuntutouch.MailSummary
import net.thunderbird.app.ubuntutouch.RefileKind
import net.thunderbird.app.ubuntutouch.settings.UtMessageListSettings
import net.thunderbird.core.preference.interaction.PostRemoveNavigation
import net.thunderbird.feature.mail.message.reader.api.ui.MessageReaderPageAction
import org.junit.Test

class ReaderRefileActionsTest {
    @Test
    fun `page actions map to the operation they file`() {
        assertThat(MessageReaderPageAction.DELETE.refileKind()).isEqualTo(RefileKind.DELETE)
        assertThat(MessageReaderPageAction.ARCHIVE.refileKind()).isEqualTo(RefileKind.ARCHIVE)
        assertThat(MessageReaderPageAction.MOVE.refileKind()).isEqualTo(RefileKind.MOVE)
        assertThat(MessageReaderPageAction.TOGGLE_READ.refileKind()).isEqualTo(null)
    }

    @Test
    fun `the delete prompt follows the confirm delete settings`() {
        val neither = UtMessageListSettings(confirmDelete = false, confirmDeleteStarred = false)
        val always = neither.copy(confirmDelete = true)
        val starredOnly = neither.copy(confirmDeleteStarred = true)

        assertThat(neither.readerDeleteNeedsConfirmation(starred = true)).isEqualTo(false)
        assertThat(always.readerDeleteNeedsConfirmation(starred = false)).isEqualTo(true)
        assertThat(starredOnly.readerDeleteNeedsConfirmation(starred = false)).isEqualTo(false)
        assertThat(starredOnly.readerDeleteNeedsConfirmation(starred = true)).isEqualTo(true)
    }
}

class PostRemoveNavigationTest {
    private val messages = listOf("a", "b", "c").map { MailSummary(it, it, "s", unread = false) }
    private val opened = LiveMailState(
        accounts = emptyList(),
        account = net.thunderbird.feature.account.AccountIdFactory.create(),
        folder = MailFolder("INBOX", "Inbox"),
        messages = messages,
        content = MailContent(messages[1], "body", complete = true),
    )

    @Test
    fun `the next or previous message of the list follows the setting`() {
        assertThat(opened.neighbourAfterRemove(PostRemoveNavigation.ReturnToMessageList)).isEqualTo(null)
        assertThat(opened.neighbourAfterRemove(PostRemoveNavigation.ShowNextMessage)).isEqualTo("c")
        assertThat(opened.neighbourAfterRemove(PostRemoveNavigation.ShowPreviousMessage)).isEqualTo("a")
    }

    @Test
    fun `the ends of the list and a message opened from elsewhere return to the list`() {
        val last = opened.copy(content = MailContent(messages[2], "body", complete = true))
        val first = opened.copy(content = MailContent(messages[0], "body", complete = true))
        assertThat(last.neighbourAfterRemove(PostRemoveNavigation.ShowNextMessage)).isEqualTo(null)
        assertThat(first.neighbourAfterRemove(PostRemoveNavigation.ShowPreviousMessage)).isEqualTo(null)
        assertThat(
            opened.copy(returnFolder = MailFolder("Other", "Other"))
                .neighbourAfterRemove(PostRemoveNavigation.ShowNextMessage),
        ).isEqualTo(null)
    }
}
