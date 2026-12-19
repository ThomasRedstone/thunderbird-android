package net.thunderbird.feature.mail.message.reader.api.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class ReaderMessageMenuTest {
    private fun menu(visibility: ReaderRefileVisibility = ReaderRefileVisibility()) =
        readerMenu(visibility, canDelete = true, canArchive = true, canMove = true)

    @Test
    fun `by default delete and read toggle are in the bar and archive and move are in the overflow`() {
        val menu = menu()

        assertEquals(listOf(ReaderMenuAction.DELETE, ReaderMenuAction.TOGGLE_READ), menu.bar)
        assertEquals(listOf(ReaderMenuAction.ARCHIVE, ReaderMenuAction.MOVE), menu.overflow)
    }

    @Test
    fun `visible actions follow Thunderbird's bar order`() {
        val menu = menu(ReaderRefileVisibility(delete = true, archive = true, move = true))

        assertEquals(
            listOf(
                ReaderMenuAction.DELETE,
                ReaderMenuAction.TOGGLE_READ,
                ReaderMenuAction.ARCHIVE,
                ReaderMenuAction.MOVE,
            ),
            menu.bar,
        )
        assertEquals(emptyList(), menu.overflow)
    }

    @Test
    fun `an action the folder cannot do is offered nowhere`() {
        val menu = readerMenu(ReaderRefileVisibility(), canDelete = false, canArchive = false, canMove = true)

        assertEquals(listOf(ReaderMenuAction.TOGGLE_READ), menu.bar)
        assertEquals(listOf(ReaderMenuAction.MOVE), menu.overflow)
    }

    @Test
    fun `a delete hidden from the bar stays reachable in the overflow`() {
        val menu = menu(ReaderRefileVisibility(delete = false))

        assertEquals(listOf(ReaderMenuAction.TOGGLE_READ), menu.bar)
        assertEquals(listOf(ReaderMenuAction.DELETE, ReaderMenuAction.ARCHIVE, ReaderMenuAction.MOVE), menu.overflow)
    }

    @Test
    fun `delete asks by the confirm delete settings`() {
        assertEquals(false, readerDeleteNeedsConfirmation(false, false, starred = true))
        assertEquals(true, readerDeleteNeedsConfirmation(true, false, starred = false))
        assertEquals(false, readerDeleteNeedsConfirmation(false, true, starred = false))
        assertEquals(true, readerDeleteNeedsConfirmation(false, true, starred = true))
    }
}
