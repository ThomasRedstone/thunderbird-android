package net.thunderbird.app.ubuntutouch

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import net.thunderbird.app.ubuntutouch.settings.UtDrawerSettings
import net.thunderbird.app.ubuntutouch.settings.UtGeneralPreferences
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.UnifiedAccountId
import net.thunderbird.feature.account.avatar.Avatar
import net.thunderbird.feature.account.avatar.DefaultAvatarMonogramCreator
import net.thunderbird.feature.account.profile.AccountProfileRepository
import net.thunderbird.feature.mail.folder.FolderId
import net.thunderbird.feature.mail.folder.FolderIdFactory
import net.thunderbird.feature.mail.folder.FolderRole
import net.thunderbird.feature.mail.folder.FolderType
import net.thunderbird.feature.mail.folder.api.Folder
import net.thunderbird.feature.navigation.drawer.api.NavigationDrawerExternalContract.DrawerConfig
import net.thunderbird.feature.navigation.drawer.api.NavigationDrawerExternalContract.DrawerConfigLoader
import net.thunderbird.feature.navigation.drawer.api.NavigationDrawerExternalContract.DrawerConfigWriter
import net.thunderbird.feature.navigation.drawer.dropdown.domain.DomainContract.UseCase
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.DisplayAccount
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.DisplayFolder
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.MailDisplayAccount
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.MailDisplayFolder
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.UnifiedDisplayAccount
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.UnifiedDisplayFolder

/**
 * Feeds Thunderbird's drawer use cases from the mailbox projection the Ubuntu Touch app already holds.
 *
 * Thunderbird's own implementations read the legacy Android stores; this adapter publishes the accounts
 * and folders of [LiveMailState] instead, and turns the drawer's sync requests into mailbox refreshes.
 * With [counts], every account's cached folders and unread counts are read too, not only the open one's.
 * With two or more accounts and `showUnifiedFolders` (on by default, as Thunderbird's `UnifiedInboxConfigurator`
 * turns it on at two accounts), the drawer also gets Thunderbird's unified account with its unified Inbox folder.
 * Folder ids are IMAP paths here, so each one gets a stable numeric id for the drawer's lifetime.
 * Folders carry their role (Inbox, Outbox, Sent, Drafts, Trash, Archive, Spam) and the server's path delimiter, so
 * the drawer orders, draws and nests them as on Android; accounts take name, colour and avatar from [profiles].
 */
@Suppress("TooManyFunctions") // Implements the drawer's use cases as one source over the same state.
internal class UtDrawerSource(
    private val preferences: UtGeneralPreferences? = null,
    private val profiles: AccountProfileRepository? = null,
    private val counts: DrawerFolderCounts? = null,
) :
    UseCase.GetDisplayAccounts,
    UseCase.GetDisplayFoldersForAccount,
    UseCase.SyncAllAccounts,
    DrawerConfigLoader,
    DrawerConfigWriter {

    private val accounts = MutableStateFlow<List<UtMailAccount>>(emptyList())
    private val folders = MutableStateFlow<Map<AccountId, List<DrawerFolderCount>>>(emptyMap())
    private val delimiters = MutableStateFlow<Map<AccountId, String>>(emptyMap())
    private val monograms = DefaultAvatarMonogramCreator()

    // Without stored preferences (tests, previews) the config lives here, as it did before the settings were wired.
    private val config = MutableStateFlow(
        DrawerConfig(showUnifiedFolders = true, showStarredCount = false, expandAllFolder = true),
    )
    private val numericIds = mutableMapOf<Pair<AccountId, String>, FolderId>()
    private val syncRequests = MutableSharedFlow<AccountId?>(extraBufferCapacity = 1)

    /** Account to refresh, or null for every account. */
    val refreshRequests: SharedFlow<AccountId?> = syncRequests

    /** Reads the cache when [counts] is set, so call it off the UI thread. */
    fun publish(state: LiveMailState) {
        val cached = counts?.let { reader -> state.accounts.associate { it.id to reader.folders(it.id) } }.orEmpty()
        val shown = cached.mapValues { (_, list) -> list.filterNot { it.hidden } }
        val open = state.account?.let { id ->
            val stored = cached[id].orEmpty().associateBy { it.folder.id }
            // The open account lists the folders the mailbox shows, with the store's counts and roles where it has
            // them, and the Outbox, which only the store has; Thunderbird's display order sorts them.
            // The folder on screen is always listed, also while the mailbox has not listed the account's folders yet
            // (an account opens on its Inbox first): Thunderbird's drawer falls back to its first folder, the Outbox,
            // when told to select a folder it does not have, and keeps that selection once the folder arrives.
            val onScreen = state.folder?.takeIf { shown -> state.folders.none { it.id == shown.id } }
            val mailbox = state.folders + listOfNotNull(onScreen)
            val listed = mailbox.filter { stored[it.id]?.hidden != true }.map { folder ->
                val count = stored[folder.id] ?: DrawerFolderCount(folder, 0)
                val type = count.type.takeUnless { it == FolderType.REGULAR } ?: inboxOrRegular(folder.id)
                count.copy(folder = folder, type = type)
            }
            val outbox = stored.values.filter { it.type == FolderType.OUTBOX }
            mapOf(id to (listed + outbox).sortedWith(drawerFolderOrder))
        }.orEmpty()
        folders.value = folders.value + shown.filterValues { it.isNotEmpty() } + open.filterValues { it.isNotEmpty() }
        counts?.let { reader -> delimiters.value = state.accounts.associate { it.id to reader.pathDelimiter(it.id) } }
        accounts.value = state.accounts
    }

    fun folder(accountId: AccountId, folderId: FolderId): MailFolder? = folders.value[accountId]
        ?.map { it.folder }?.firstOrNull { numericId(accountId, it.id) == folderId }

    fun drawerFolderId(accountId: AccountId, folder: MailFolder?): String? = folder?.let {
        "${accountId}_${numericId(accountId, it.id)}"
    }

    override fun invoke(showUnifiedAccount: Boolean): Flow<List<DisplayAccount>> = combine(
        accounts,
        folders,
        profiles?.getAll() ?: flowOf(emptyList()),
    ) { list, all, profileList ->
        val byId = profileList.associateBy { it.id }
        val mail = list.map { account ->
            val profile = byId[account.id]
            // The Outbox's count is its message count, not unread mail (Android leaves it out of the account's too).
            val mailFolders = all[account.id].orEmpty().filter { it.type != FolderType.OUTBOX }
            MailDisplayAccount(
                id = account.id,
                name = profile?.name ?: account.displayName,
                email = account.address,
                color = profile?.color ?: accountColor(account.id),
                avatar = profile?.avatar
                    ?: Avatar.Monogram(account.id, monograms.create(account.displayName, account.address)),
                hasAutoExpandFolder = true,
                unreadMessageCount = mailFolders.sumOf { it.unread },
                starredMessageCount = mailFolders.sumOf { it.starred },
                hasError = false,
            )
        }
        if (showUnifiedAccount && unifiedInboxAvailable(list.size)) {
            val unread = list.sumOf { unreadInInbox(all[it.id]) }
            val starred = list.sumOf { starredInInbox(all[it.id]) }
            listOf(
                UnifiedDisplayAccount(unreadMessageCount = unread, starredMessageCount = starred, hasError = false),
            ) +
                mail
        } else {
            mail
        }
    }

    override fun invoke(accountId: AccountId): Flow<List<DisplayFolder>> = if (accountId == UnifiedAccountId) {
        combine(accounts, folders) { list, all ->
            val unread = list.sumOf { unreadInInbox(all[it.id]) }
            val starred = list.sumOf { starredInInbox(all[it.id]) }
            listOf<DisplayFolder>(UnifiedDisplayFolder(FolderRole.INBOX, unread, starredMessageCount = starred))
        }
    } else {
        combine(folders, delimiters) { all, paths ->
            val delimiter = paths[accountId] ?: DEFAULT_FOLDER_PATH_DELIMITER
            all[accountId].orEmpty().map { it.toDisplayFolder(accountId, delimiter) }
        }
    }

    private fun unreadInInbox(counts: List<DrawerFolderCount>?): Int =
        counts.orEmpty().filter { it.folder.id.equals(INBOX, ignoreCase = true) }.sumOf { it.unread }

    private fun starredInInbox(counts: List<DrawerFolderCount>?): Int =
        counts.orEmpty().filter { it.folder.id.equals(INBOX, ignoreCase = true) }.sumOf { it.starred }

    override fun invoke(): Flow<Result<Unit>> = flowOf(Result.success(syncRequests.tryEmit(null).let { }))

    override fun loadDrawerConfigFlow(): Flow<DrawerConfig> = preferences?.drawer?.map { it.toConfig() } ?: config

    override fun writeDrawerConfig(drawerConfig: DrawerConfig) {
        if (preferences != null) {
            preferences.setDrawer(
                UtDrawerSettings(
                    showUnifiedInbox = drawerConfig.showUnifiedFolders,
                    showStarredCount = drawerConfig.showStarredCount,
                    expandAllFolders = drawerConfig.expandAllFolder,
                ),
            )
        } else {
            config.value = drawerConfig
        }
    }

    /** Backs [UseCase.SyncAccount], whose signature clashes with [UseCase.GetDisplayFoldersForAccount]. */
    fun syncAccount(accountId: AccountId): Flow<Result<Unit>> =
        flowOf(Result.success(syncRequests.tryEmit(accountId).let { }))

    private fun DrawerFolderCount.toDisplayFolder(accountId: AccountId, delimiter: String): DisplayFolder =
        MailDisplayFolder(
            accountId = accountId,
            folder = Folder(
                id = numericId(accountId, folder.id),
                name = folder.name,
                type = type.takeUnless { it == FolderType.REGULAR } ?: inboxOrRegular(folder.id),
                isLocalOnly = type == FolderType.OUTBOX,
            ),
            isInTopGroup = topGroup,
            unreadMessageCount = unread,
            starredMessageCount = starred,
            pathDelimiter = delimiter,
        )

    @Synchronized
    private fun numericId(accountId: AccountId, folderId: String): FolderId =
        numericIds.getOrPut(accountId to folderId) { FolderIdFactory.create() }

    private fun UtDrawerSettings.toConfig() = DrawerConfig(
        showUnifiedFolders = showUnifiedInbox,
        showStarredCount = showStarredCount,
        expandAllFolder = expandAllFolders,
    )

    private companion object {
        const val INBOX = "INBOX"

        /** Thunderbird's account palette (`account_colors.xml`); UT accounts store no colour, so the id picks one. */
        val ACCOUNT_COLORS = intArrayOf(
            0xFFFFB300.toInt(), 0xFFFB8C00.toInt(), 0xFFF4511E.toInt(), 0xFFE53935.toInt(),
            0xFFC0CA33.toInt(), 0xFF7CB342.toInt(), 0xFF388E3C.toInt(), 0xFF00897B.toInt(),
            0xFF00ACC1.toInt(), 0xFF039BE5.toInt(), 0xFF1976D2.toInt(), 0xFF3949AB.toInt(),
            0xFFE91E63.toInt(), 0xFF8E24AA.toInt(), 0xFF5E35B1.toInt(), 0xFF455A64.toInt(),
        )

        fun accountColor(accountId: AccountId): Int =
            ACCOUNT_COLORS[Math.floorMod(accountId.toString().hashCode(), ACCOUNT_COLORS.size)]
    }
}
