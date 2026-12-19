package net.thunderbird.feature.mail.message.reader.api.domain

import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlin.test.Test

class ReaderMessageMenuTest {
    private fun menu(visibility: ReaderRefileVisibility = ReaderRefileVisibility()) =
        readerMenu(visibility, canDelete = true, canArchive = true, canMove = true)

    @Test
    fun `by default delete and read toggle are in the bar and archive and move are in the overflow`() {
        val menu = menu()

        assertThat(
            menu.bar,
        ).isEqualTo(listOf(ReaderMenuAction.TOGGLE_STAR, ReaderMenuAction.DELETE, ReaderMenuAction.TOGGLE_READ))
        assertThat(menu.overflow).isEqualTo(listOf(ReaderMenuAction.ARCHIVE, ReaderMenuAction.MOVE))
    }

    @Test
    fun `visible actions follow Thunderbird's bar order`() {
        val menu = menu(ReaderRefileVisibility(delete = true, archive = true, move = true))

        assertThat(menu.bar).isEqualTo(
            listOf(
                ReaderMenuAction.TOGGLE_STAR,
                ReaderMenuAction.DELETE,
                ReaderMenuAction.TOGGLE_READ,
                ReaderMenuAction.ARCHIVE,
                ReaderMenuAction.MOVE,
            ),
        )
        assertThat(menu.overflow).isEqualTo(emptyList())
    }

    @Test
    fun `an action the folder cannot do is offered nowhere`() {
        val menu = readerMenu(ReaderRefileVisibility(), canDelete = false, canArchive = false, canMove = true)

        assertThat(menu.bar).isEqualTo(listOf(ReaderMenuAction.TOGGLE_STAR, ReaderMenuAction.TOGGLE_READ))
        assertThat(menu.overflow).isEqualTo(listOf(ReaderMenuAction.MOVE))
    }

    @Test
    fun `a delete hidden from the bar stays reachable in the overflow`() {
        val menu = menu(ReaderRefileVisibility(delete = false))

        assertThat(menu.bar).isEqualTo(listOf(ReaderMenuAction.TOGGLE_STAR, ReaderMenuAction.TOGGLE_READ))
        assertThat(
            menu.overflow,
        ).isEqualTo(listOf(ReaderMenuAction.DELETE, ReaderMenuAction.ARCHIVE, ReaderMenuAction.MOVE))
    }

    @Test
    fun `the star is first in the bar and absent when the message cannot be flagged`() {
        val flaggable = readerMenu(ReaderRefileVisibility(), canDelete = true, canArchive = true, canMove = true)
        val outbox = readerMenu(
            ReaderRefileVisibility(),
            canDelete = true,
            canArchive = true,
            canMove = true,
            canFlag = false,
        )

        assertThat(flaggable.bar.first()).isEqualTo(ReaderMenuAction.TOGGLE_STAR)
        assertThat(ReaderMenuAction.TOGGLE_STAR in outbox).isEqualTo(false)
    }

    @Test
    fun `delete asks by the confirm delete settings`() {
        assertThat(readerDeleteNeedsConfirmation(false, false, starred = true)).isEqualTo(false)
        assertThat(readerDeleteNeedsConfirmation(true, false, starred = false)).isEqualTo(true)
        assertThat(readerDeleteNeedsConfirmation(false, true, starred = false)).isEqualTo(false)
        assertThat(readerDeleteNeedsConfirmation(false, true, starred = true)).isEqualTo(true)
    }

    @Test
    fun `unsubscribe, headers, edit as new and export follow the overflow in Thunderbird's order when offered`() {
        val menu = readerMenu(
            ReaderRefileVisibility(),
            canDelete = true,
            canArchive = true,
            canMove = true,
            canEditAsNew = true,
            canUnsubscribe = true,
            canShowHeaders = true,
            canExport = true,
        )

        assertThat(menu.overflow.takeLast(4)).isEqualTo(
            listOf(
                ReaderMenuAction.EDIT_AS_NEW,
                ReaderMenuAction.UNSUBSCRIBE,
                ReaderMenuAction.SHOW_HEADERS,
                ReaderMenuAction.EXPORT_EML,
            ),
        )
    }

    @Test
    fun `the extra actions are absent unless offered`() {
        val menu = readerMenu(ReaderRefileVisibility(), canDelete = true, canArchive = true, canMove = true)

        assertThat(ReaderMenuAction.UNSUBSCRIBE in menu).isEqualTo(false)
        assertThat(ReaderMenuAction.SHOW_HEADERS in menu).isEqualTo(false)
        assertThat(ReaderMenuAction.EDIT_AS_NEW in menu).isEqualTo(false)
        assertThat(ReaderMenuAction.EXPORT_EML in menu).isEqualTo(false)
    }
}
