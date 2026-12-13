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

data class ReaderDisplayRecipients<out T>(val recipientNames: List<T>, val numberOfRecipients: Int) {
    override fun toString(): String = "ReaderDisplayRecipients(redacted)"
}

/** "me, Alice, +2" style line; the count is of recipients not named. */
fun ReaderDisplayRecipients<String>.summary(): String {
    val hidden = numberOfRecipients - recipientNames.size
    return (recipientNames + listOfNotNull(if (hidden > 0) "+$hidden" else null)).joinToString(", ")
}

/**
 * Pick the recipients to show in the collapsed header, moved from the Android `DisplayRecipientsExtractor`:
 * the user's own identity (if addressed) comes first, then others in To, Cc, Bcc order, up to
 * [maxNumberOfDisplayRecipients] names in total.
 *
 * Generic over the address type [A] and name type [T] so Android can keep styled names.
 */
fun <A, T> extractDisplayRecipients(
    to: List<A>,
    cc: List<A>,
    bcc: List<A>,
    isIdentity: (A) -> Boolean,
    identityName: (A) -> T,
    displayName: (A) -> T,
    maxNumberOfDisplayRecipients: Int,
): ReaderDisplayRecipients<T> {
    val all = to + cc + bcc
    val identityIndex = all.indexOfFirst(isIdentity)
    val limit = if (identityIndex >= 0) maxNumberOfDisplayRecipients - 1 else maxNumberOfDisplayRecipients
    val others = all.filterIndexed { index, _ -> index != identityIndex }.take(limit.coerceAtLeast(0))
        .map(displayName)
    val names = if (identityIndex >= 0) listOf(identityName(all[identityIndex])) + others else others
    return ReaderDisplayRecipients(names, all.size)
}

enum class ReaderRecipientKind { To, Cc, Bcc }

/** One labelled row of the expanded header. */
data class ReaderRecipientGroup(val kind: ReaderRecipientKind, val names: List<String>) {
    override fun toString(): String = "ReaderRecipientGroup(redacted)"
}

/** Every recipient, grouped by header, for the expanded header. Empty groups are left out. */
fun expandedRecipientGroups(
    to: List<ReaderAddress>,
    cc: List<ReaderAddress>,
    bcc: List<ReaderAddress>,
    isIdentity: (ReaderAddress) -> Boolean,
    formatter: ReaderRecipientFormatter,
    meText: String,
): List<ReaderRecipientGroup> = listOf(
    ReaderRecipientKind.To to to,
    ReaderRecipientKind.Cc to cc,
    ReaderRecipientKind.Bcc to bcc,
).filter { (_, addresses) -> addresses.isNotEmpty() }.map { (kind, addresses) ->
    ReaderRecipientGroup(kind, addresses.map { if (isIdentity(it)) meText else formatter.displayName(it) })
}
