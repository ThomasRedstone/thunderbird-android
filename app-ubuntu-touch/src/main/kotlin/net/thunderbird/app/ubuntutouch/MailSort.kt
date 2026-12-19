package net.thunderbird.app.ubuntutouch

import java.text.Normalizer
import java.util.Locale
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.core.android.account.SortType

/**
 * Thunderbird's message list order: one primary [SortType] plus an ascending flag remembered for each type
 * (the legacy account's `sortTypeEnum` and `sortAscending.<TYPE>` settings). Messages tie on date, whose own
 * direction is the remembered one for [SortType.SORT_DATE], exactly as in Thunderbird's secondary criterion.
 */
internal class MailSort private constructor(
    val type: SortType,
    /** Effective direction of every type, so equal orders compare equal however they were reached. */
    private val directions: Map<SortType, Boolean>,
) {
    val ascending: Boolean get() = ascendingOf(type)

    /** The direction the secondary date criterion uses; for a date sort it is the primary direction. */
    val dateAscending: Boolean get() = ascendingOf(SortType.SORT_DATE)

    fun ascendingOf(type: SortType): Boolean = directions.getValue(type)

    /** Choosing another type keeps that type's remembered direction, as Thunderbird's sort menu does. */
    fun withType(type: SortType): MailSort = MailSort(type, directions)

    /** Choosing the current type again flips its direction. */
    fun toggled(): MailSort = withAscending(type, !ascending)

    fun withAscending(type: SortType, ascending: Boolean): MailSort =
        MailSort(this.type, directions + (type to ascending))

    override fun equals(other: Any?): Boolean =
        other is MailSort && type == other.type && directions == other.directions

    override fun hashCode(): Int = 31 * type.hashCode() + directions.hashCode()

    override fun toString(): String = "MailSort($type, ascending=$ascending, dateAscending=$dateAscending)"

    companion object {
        fun of(type: SortType, directions: Map<SortType, Boolean> = emptyMap()): MailSort =
            MailSort(type, SortType.entries.associateWith { directions[it] ?: it.isDefaultAscending })

        val NEWEST = of(SortType.SORT_DATE)
        val OLDEST = of(SortType.SORT_DATE, mapOf(SortType.SORT_DATE to true))
        val SUBJECT = of(SortType.SORT_SUBJECT)
        val SENDER = of(SortType.SORT_SENDER)
        val UNREAD = of(SortType.SORT_UNREAD)
        val STARRED = of(SortType.SORT_FLAGGED)

        /** One order per Thunderbird sort type, each in its default direction. */
        val entries: List<MailSort> = SortType.entries.map { of(it) }
    }
}

/** Called on the cache reader's IO dispatcher; sorting neither authenticates nor changes server state. */
internal fun LiveMailState.sortedForDisplay(): LiveMailState {
    val comparator = sort.comparator()
    return copy(
        messages = messages.sortedWith(comparator),
        searchHits = searchHits.sortedWith(
            Comparator<CachedMailHit> { first, second -> comparator.compare(first.message, second.message) }
                .thenBy { it.account.toString() }.thenBy { it.folder.id },
        ),
    )
}

private fun MailSort.comparator(): Comparator<MailSummary> {
    val date = dateComparator(dateAscending) { it.effectiveDate }
    val keys = mutableMapOf<MailSummary, String>()
    // Date and arrival have no secondary criterion; every other type falls back to the date direction.
    val primary: Comparator<MailSummary>? = when (type) {
        SortType.SORT_DATE -> null

        SortType.SORT_ARRIVAL -> dateComparator(ascending) { it.arrivalDate ?: it.effectiveDate }

        SortType.SORT_SUBJECT -> text(ascending) { keys.getOrPut(it) { sortText(it.subject) } }

        SortType.SORT_SENDER -> text(ascending) { keys.getOrPut(it) { sortText(it.sender) } }

        // Ascending puts the unread, starred and attachment-carrying messages first (Thunderbird's own labels).
        SortType.SORT_UNREAD -> flagFirst(ascending) { it.unread }

        SortType.SORT_FLAGGED -> flagFirst(ascending) { it.starred }

        SortType.SORT_ATTACHMENT -> flagFirst(ascending) { it.hasAttachments }
    }
    return (primary?.then(date) ?: date).thenBy { it.id }
}

private fun text(ascending: Boolean, key: (MailSummary) -> String): Comparator<MailSummary> =
    if (ascending) compareBy(key) else compareByDescending(key)

private fun flagFirst(ascending: Boolean, flag: (MailSummary) -> Boolean): Comparator<MailSummary> =
    if (ascending) compareByDescending(flag) else compareBy(flag)

/** Unknown dates stay last in either direction; comparisons avoid timestamp subtraction/overflow. */
private fun dateComparator(ascending: Boolean, date: (MailSummary) -> Long?): Comparator<MailSummary> =
    compareBy<MailSummary> { date(it) == null }.thenComparator { first, second ->
        val firstDate = date(first) ?: 0L
        val secondDate = date(second) ?: 0L
        if (ascending) firstDate.compareTo(secondDate) else secondDate.compareTo(firstDate)
    }

private fun sortText(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFC).lowercase(Locale.ROOT)
