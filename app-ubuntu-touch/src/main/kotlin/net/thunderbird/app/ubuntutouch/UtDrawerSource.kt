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
import net.thunderbird.feature.mail.folder.FolderIdFactory
import net.thunderbird.feature.mail.folder.FolderId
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
 */
@Suppress("TooManyFunctions") // Implements the drawer's use cases as one source over the same state.
internal class UtDrawerSource(
    private val preferences: UtGeneralPreferences? = null,
    private val counts: DrawerFolderCounts? = null,
) :
    UseCase.GetDisplayAccounts,
    UseCase.GetDisplayFoldersForAccount,
    UseCase.SyncAllAccounts,
    DrawerConfigLoader,
    DrawerConfigWriter {

    private val accounts = MutableStateFlow<List<UtMailAccount>>(emptyList())
    private val folders = MutableStateFlow<Map<AccountId, List<DrawerFolderCount>>>(emptyMap())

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
            val stored = cached[id].orEmpty()
            val unread = stored.associate { it.folder.id to it.unread }
            // The store holds Thunderbird's display order (Inbox, then special folders); folders it lacks go last.
            val rank = stored.withIndex().associate { (index, it) -> it.folder.id to index }
            val hidden = stored.filter { it.hidden }.map { it.folder.id }.toSet()
            val ordered = state.folders.filter { it.id !in hidden }.sortedBy { rank[it.id] ?: Int.MAX_VALUE }
            val starred = stored.associate { it.folder.id to it.starred }
            mapOf(id to ordered.map { DrawerFolderCount(it, unread[it.id] ?: 0, starred = starred[it.id] ?: 0) })
        }.orEmpty()
        folders.value = folders.value + shown.filterValues { it.isNotEmpty() } + open.filterValues { it.isNotEmpty() }
        accounts.value = state.accounts
    }

    fun folder(accountId: AccountId, folderId: FolderId): MailFolder? = folders.value[accountId]
        ?.map { it.folder }?.firstOrNull { numericId(accountId, it.id) == folderId }

    fun drawerFolderId(accountId: AccountId, folder: MailFolder?): String? = folder?.let {
        "${accountId}_${numericId(accountId, it.id)}"
    }

    override fun invoke(showUnifiedAccount: Boolean): Flow<List<DisplayAccount>> = combine(accounts, folders) {
            list,
            all,
        ->
        val mail = list.map { account ->
            MailDisplayAccount(
                id = account.id,
                name = account.displayName,
                email = account.address,
                color = accountColor(account.id),
                avatar = Avatar.Monogram(account.id, account.displayName.take(1).uppercase()),
                hasAutoExpandFolder = true,
                unreadMessageCount = all[account.id].orEmpty().sumOf { it.unread },
                starredMessageCount = all[account.id].orEmpty().sumOf { it.starred },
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
        folders.map { all ->
            all[accountId].orEmpty().map { it.folder.toDisplayFolder(accountId, it.unread, it.starred) }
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

    private fun MailFolder.toDisplayFolder(accountId: AccountId, unread: Int, starred: Int): DisplayFolder {
        val inbox = id.equals(INBOX, ignoreCase = true)
        return MailDisplayFolder(
            accountId = accountId,
            folder = Folder(
                id = numericId(accountId, id),
                name = name,
                type = if (inbox) FolderType.INBOX else FolderType.REGULAR,
                isLocalOnly = false,
            ),
            isInTopGroup = inbox,
            unreadMessageCount = unread,
            starredMessageCount = starred,
            pathDelimiter = "/",
        )
    }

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
