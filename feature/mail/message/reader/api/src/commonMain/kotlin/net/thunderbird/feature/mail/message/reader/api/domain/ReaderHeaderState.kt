package net.thunderbird.feature.mail.message.reader.api.domain

/**
 * The text decisions of Thunderbird's message header, moved out of the Android `MessageHeader` view: the avatar
 * letter, the collapsed "To:" summary and the expanded recipient list. Hosts draw it with
 * `ReaderMessageHeader`.
 */
data class ReaderHeaderState(
    val senderName: String,
    val senderAddress: String? = null,
    val avatarLetter: String = FALLBACK_CONTACT_LETTER,
    /** The sender's contact picture, drawn instead of the letter when it loads; null when there is none. */
    val avatarUrl: String? = null,
    val date: String? = null,
    val starred: Boolean = false,
    /** Collapsed recipient line such as "me, Alice, +2". */
    val recipientSummary: String? = null,
    val recipientGroups: List<ReaderRecipientGroup> = emptyList(),
    val expanded: Boolean = false,
    val cryptoStatus: ReaderCryptoStatus = ReaderCryptoStatus.DISABLED,
) {
    /** Only worth a "show details" control when there is something more than the collapsed line to see. */
    val canExpand: Boolean get() = recipientGroups.isNotEmpty() || !senderAddress.isNullOrBlank()

    /** Show the address under the name only when the name is not already the address. */
    val showSenderAddress: Boolean
        get() = !senderAddress.isNullOrBlank() && !senderName.equals(senderAddress, ignoreCase = true)

    val showCryptoChip: Boolean get() = cryptoStatus != ReaderCryptoStatus.DISABLED

    fun toggled(): ReaderHeaderState = if (canExpand) copy(expanded = !expanded) else this

    override fun toString(): String = "ReaderHeaderState(redacted)"
}

const val FALLBACK_CONTACT_LETTER = "?"

private val CONTACT_LETTER_PATTERN = Regex("\\p{L}\\p{M}*")

/** The first letter of the display name (or address), upper-cased, as Thunderbird's contact avatar shows it. */
fun contactLetter(personal: String?, address: String): String =
    CONTACT_LETTER_PATTERN.find(personal ?: address)?.value?.uppercase() ?: FALLBACK_CONTACT_LETTER
