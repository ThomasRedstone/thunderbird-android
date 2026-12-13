package net.thunderbird.feature.mail.folder.api

import net.thunderbird.feature.mail.folder.FolderType

/**
 * Implements the automatic special folder selection strategy.
 */
public class SpecialFolderSelectionStrategy {
    public fun selectSpecialFolder(
        folders: List<RemoteFolder>,
        type: FolderType,
    ): RemoteFolder? {
        return folders.firstOrNull { folder -> folder.type == type }
    }
}
