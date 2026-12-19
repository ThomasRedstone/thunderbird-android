package net.thunderbird.feature.mail.folder.picker

import net.thunderbird.feature.mail.folder.FolderType

/**
 * The list rules of Thunderbird's choose-folder screen, free of any UI toolkit: the Outbox and the folder being left
 * are never offered, and the user's text narrows the list by display name.
 */
public object ChooseFolderList {
    /** Every folder except the Outbox and [currentFolderId]. */
    public fun <Id : Any> visible(folders: List<FolderChoice<Id>>, currentFolderId: Id?): List<FolderChoice<Id>> =
        folders.filter { it.type != FolderType.OUTBOX && it.id != currentFolderId }

    /**
     * [folders] without the hidden ones, unless [showHidden]: Thunderbird's "Show hidden folders" option, off by
     * default. The folder [keep] (the one already chosen) stays listed even if hidden.
     */
    public fun <Id : Any> withHidden(
        folders: List<FolderChoice<Id>>,
        showHidden: Boolean,
        keep: Id? = null,
    ): List<FolderChoice<Id>> = if (showHidden) folders else folders.filter { !it.isHidden || it.id == keep }

    /** True when at least one of [folders] is hidden, so "Show hidden folders" has something to do. */
    public fun <Id : Any> hasHidden(folders: List<FolderChoice<Id>>): Boolean = folders.any { it.isHidden }

    /**
     * True when [name] contains any space-separated word of [query], or [query] is blank. [normalize] folds case, so
     * a platform can pass its locale-aware lowercase.
     */
    public fun matches(
        name: String,
        query: CharSequence?,
        normalize: (String) -> String = { it.lowercase() },
    ): Boolean {
        if (query.isNullOrEmpty()) return true

        val folded = normalize(name)
        return query.split(' ').filter { it.isNotEmpty() }.map(normalize).any { it in folded }
    }

    /** The folders whose name matches [query] (see [matches]); all of them when it is blank. */
    public fun <Id : Any> filter(
        folders: List<FolderChoice<Id>>,
        query: CharSequence?,
        normalize: (String) -> String = { it.lowercase() },
    ): List<FolderChoice<Id>> = folders.filter { matches(it.displayName, query, normalize) }

    /** The position of [folderId] in [folders], or null when it is not listed. */
    public fun <Id : Any> indexOf(folders: List<FolderChoice<Id>>, folderId: Id?): Int? {
        if (folderId == null) return null
        return folders.indexOfFirst { it.id == folderId }.takeIf { it != -1 }
    }

    /**
     * The folders of [folders] named by [recentIds], in that order (newest first). A recent folder no longer in
     * [folders] (renamed, or the folder being left) is skipped.
     */
    public fun <Id : Any> recent(folders: List<FolderChoice<Id>>, recentIds: List<Id>): List<FolderChoice<Id>> =
        recentIds.mapNotNull { id -> folders.firstOrNull { it.id == id } }

    /** Folders that can accept a message now: the only ones a move should offer as a destination. */
    public fun <Id : Any> selectable(folders: List<FolderChoice<Id>>): List<FolderChoice<Id>> =
        folders.filter { it.isReady }
}
