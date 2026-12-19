package net.thunderbird.feature.mail.folder.picker

import net.thunderbird.feature.mail.folder.FolderType

/**
 * One folder as the folder picker shows it. [Id] is the platform's folder key: a database id on Android, the server
 * path on Ubuntu Touch. [isReady] is false for a folder that cannot accept a message yet (for example never
 * synced). [isHidden] is true for a folder the user hid in the folder settings; the picker leaves it out unless the
 * user asks to see hidden folders.
 */
public data class FolderChoice<out Id : Any>(
    val id: Id,
    val displayName: String,
    val type: FolderType = FolderType.REGULAR,
    val isReady: Boolean = true,
    val isHidden: Boolean = false,
)
