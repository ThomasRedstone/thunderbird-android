package net.thunderbird.app.ubuntutouch.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import net.thunderbird.app.ubuntutouch.RefileKind
import net.thunderbird.app.ubuntutouch.settings.UtMessageListSettings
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
