package net.thunderbird.feature.mail.message.reader.api.domain

/** A mailbox as the reader header sees it: the bare address plus the optional display name. */
data class ReaderAddress(val address: String, val personal: String? = null) {
    override fun toString(): String = "ReaderAddress(redacted)"
}

/**
 * Display name rules for header recipients, moved from the Android `RealMessageViewRecipientFormatter`.
 *
 * Contact lookup and coloured spans stay with the Android host; this is the part that only depends on the address.
 *
 * @param meText What the user's own identity is called in the header ("me").
 * @param showCorrespondentNames When false, only bare addresses are shown.
 */
class ReaderRecipientFormatter(
    private val meText: String,
    private val showCorrespondentNames: Boolean = true,
) {
    fun displayName(address: ReaderAddress): String {
        if (!showCorrespondentNames) return address.address
        return address.personal?.takeIf {
            it.isNotBlank() && !it.equals(meText, ignoreCase = true) && !isSpoofAddress(it)
        } ?: address.address
    }

    /** A display name that contains an address is only trusted when that address is a "(user@host)" comment. */
    private fun isSpoofAddress(displayName: String): Boolean {
        val atIndex = displayName.indexOf('@')
        return if (atIndex > 0) displayName[atIndex - 1] != '(' else false
    }
}

data class ReaderDisplayRecipients(val recipientNames: List<String>, val numberOfRecipients: Int) {
    override fun toString(): String = "ReaderDisplayRecipients(redacted)"

    /** "me, Alice, +2" style line; the count is of recipients not named. */
    fun summary(): String {
        val hidden = numberOfRecipients - recipientNames.size
        return (recipientNames + listOfNotNull(if (hidden > 0) "+$hidden" else null)).joinToString(", ")
    }
}

/**
 * Pick the recipients to show in the collapsed header, moved from the Android `DisplayRecipientsExtractor`:
 * the user's own identity (if addressed) comes first as [meText], then others in To, Cc, Bcc order.
 */
fun extractDisplayRecipients(
    to: List<ReaderAddress>,
    cc: List<ReaderAddress>,
    bcc: List<ReaderAddress>,
    isIdentity: (ReaderAddress) -> Boolean,
    formatter: ReaderRecipientFormatter,
    meText: String,
    maxNumberOfDisplayRecipients: Int,
): ReaderDisplayRecipients {
    val all = to + cc + bcc
    val identity = all.firstOrNull(isIdentity)
    val limit = if (identity != null) maxNumberOfDisplayRecipients - 1 else maxNumberOfDisplayRecipients
    val others = all.asSequence().filter { it !== identity }.map(formatter::displayName).take(limit.coerceAtLeast(0))
    val names = if (identity != null) listOf(meText) + others else others.toList()
    return ReaderDisplayRecipients(names.toList(), all.size)
}
