package net.thunderbird.feature.mail.folder.picker

/**
 * The folders last chosen as the target of a move or copy, per [Owner] (an account), newest first. Thunderbird keeps
 * the last one of each account so its folder chooser can bring it forward next time; this keeps a few, in memory only,
 * so it resets when the app restarts.
 */
public class RecentFolders<Owner : Any, Id : Any>(private val limit: Int = DEFAULT_LIMIT) {
    private val byOwner = mutableMapOf<Owner, List<Id>>()

    init {
        require(limit > 0)
    }

    /** The recent folders of [owner], newest first. */
    public fun get(owner: Owner): List<Id> = synchronized(byOwner) { byOwner[owner].orEmpty() }

    /** Records [folder] as the newest choice of [owner]; an earlier mention moves up rather than repeating. */
    public fun add(owner: Owner, folder: Id) {
        synchronized(byOwner) {
            byOwner[owner] = (listOf(folder) + byOwner[owner].orEmpty().filter { it != folder }).take(limit)
        }
    }

    public companion object {
        public const val DEFAULT_LIMIT: Int = 3
    }
}
