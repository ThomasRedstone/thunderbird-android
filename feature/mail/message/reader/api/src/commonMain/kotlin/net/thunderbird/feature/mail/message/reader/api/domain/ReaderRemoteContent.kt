package net.thunderbird.feature.mail.message.reader.api.domain

/** What the reader chose about remote pictures in one message; the default is to keep them blocked. */
enum class ReaderRemoteContentChoice { Undecided, Allowed, Blocked }

/**
 * Thunderbird's "show pictures" prompt state. The prompt is offered only while the message has remote pictures and
 * the reader has not decided; the body adapter (HTML viewer) is told the choice and does the blocking.
 */
data class ReaderRemoteContent(
    val hasRemoteImages: Boolean = false,
    val choice: ReaderRemoteContentChoice = ReaderRemoteContentChoice.Undecided,
) {
    val showPrompt: Boolean get() = hasRemoteImages && choice == ReaderRemoteContentChoice.Undecided

    val allowImages: Boolean get() = hasRemoteImages && choice == ReaderRemoteContentChoice.Allowed

    /** Whether the viewer may still offer its own "show pictures" control (not after the reader said no). */
    val offerInViewer: Boolean get() = hasRemoteImages && choice != ReaderRemoteContentChoice.Blocked

    fun choose(allow: Boolean): ReaderRemoteContent =
        copy(choice = if (allow) ReaderRemoteContentChoice.Allowed else ReaderRemoteContentChoice.Blocked)
}
