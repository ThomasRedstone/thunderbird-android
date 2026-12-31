package net.thunderbird.app.ubuntutouch.ui

import net.thunderbird.app.ubuntutouch.CachedSearchScope
import net.thunderbird.app.ubuntutouch.LiveMailRepository
import net.thunderbird.app.ubuntutouch.MailFolder
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderRole

/** Thunderbird's default folder (`DefaultFolderProvider`): the Inbox, else the first folder listed. */
internal fun LiveMailRepository.defaultFolder(account: AccountId, folders: List<MailFolder>): MailFolder? =
    folderWithRole(account, FolderRole.INBOX)?.let { inbox -> folders.find { it.id == inbox.id } }
        ?: folders.firstOrNull()

/** The account's list opened on [folder], with no message, thread, search or return point left over. */
internal fun LiveMailState.openedOn(folder: MailFolder): LiveMailState = copy(
    folder = folder,
    messages = emptyList(),
    content = null,
    query = "",
    searchScope = CachedSearchScope.FOLDER,
    searchHits = emptyList(),
    returnFolder = null,
    returnAccount = null,
    thread = null,
    notice = null,
)

/**
 * Where back goes from an account's list: its default folder, unless the list already shows that folder with no
 * search over it, where back has nothing left to undo.
 */
internal fun LiveMailState.listBackTarget(repository: LiveMailRepository): MailFolder? =
    account?.let { account -> repository.defaultFolder(account, folders.ifEmpty { repository.folders(account) }) }
        ?.takeUnless { default ->
            folder?.id == default.id && query.isBlank() && searchScope == CachedSearchScope.FOLDER
        }
