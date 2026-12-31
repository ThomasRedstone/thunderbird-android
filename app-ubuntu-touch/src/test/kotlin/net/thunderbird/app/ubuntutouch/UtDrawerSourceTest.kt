package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import net.thunderbird.app.ubuntutouch.settings.UtDrawerSettings
import net.thunderbird.app.ubuntutouch.settings.UtGeneralPreferences
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.account.UnifiedAccountId
import net.thunderbird.feature.account.avatar.Avatar
import net.thunderbird.feature.account.profile.AccountProfile
import net.thunderbird.feature.account.profile.AccountProfileRepository
import net.thunderbird.feature.mail.folder.FolderIdFactory
import net.thunderbird.feature.mail.folder.FolderType
import net.thunderbird.feature.navigation.drawer.api.NavigationDrawerExternalContract.DrawerConfig
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.MailDisplayAccount
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.MailDisplayFolder
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.UnifiedDisplayFolder
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UtDrawerSourceTest {
    @get:Rule val directory = TemporaryFolder()

    private val server = ServerSettings(
        "imap",
        "imap.example.invalid",
        993,
        ConnectionSecurity.SSL_TLS_REQUIRED,
        AuthType.PLAIN,
        "fixture",
        null,
        null,
    )
    private val account = UtMailAccount(
        AccountIdFactory.create(),
        "fixture",
        "fixture@example.invalid",
        server,
        server.copy(type = "smtp", port = 465),
        "fixture-key",
    )
    private val inbox = MailFolder("INBOX", "Inbox")
    private val archive = MailFolder("Archive", "Archive")

    @Test
    fun `publishes accounts and the open account's folders`() = runTest {
        val source = UtDrawerSource()
        source.publish(LiveMailState(listOf(account), account.id, listOf(inbox, archive)))

        val accounts = source(showUnifiedAccount = false).first()
        assertThat(accounts.map { (it as MailDisplayAccount).name }).containsExactly("fixture")
        assertThat((accounts.single() as MailDisplayAccount).email).isEqualTo("fixture@example.invalid")

        val folders = source(account.id).first().map { it as MailDisplayFolder }
        assertThat(folders.map { it.folder.name }).containsExactly("Inbox", "Archive")
        assertThat(folders.map { it.folder.type }).containsExactly(FolderType.INBOX, FolderType.REGULAR)
        // The top group is the folder's own setting, off by default on Android (the Inbox sorts first by its type).
        assertThat(folders.map { it.isInTopGroup }).containsExactly(false, false)
    }

    @Test
    fun `maps the drawer's numeric folder id back to the mailbox folder`() = runTest {
        val source = UtDrawerSource()
        source.publish(LiveMailState(listOf(account), account.id, listOf(inbox, archive)))
        val drawerFolder = source(account.id).first()
            .map { it as MailDisplayFolder }
            .single { it.folder.name == "Archive" }

        assertThat(source.folder(account.id, drawerFolder.folder.id)).isEqualTo(archive)
        assertThat(source.drawerFolderId(account.id, archive)).isEqualTo(drawerFolder.folderId)
        assertThat(source.folder(account.id, FolderIdFactory.create())).isNull()
    }

    @Test
    fun `keeps folders of accounts opened earlier`() = runTest {
        val other = account.copy(id = AccountIdFactory.create(), displayName = "other")
        val source = UtDrawerSource()
        source.publish(LiveMailState(listOf(account, other), account.id, listOf(inbox)))
        source.publish(LiveMailState(listOf(account, other), other.id, listOf(archive)))

        assertThat(source(account.id).first().map { (it as MailDisplayFolder).folder.name }).containsExactly("Inbox")
        assertThat(source(other.id).first().map { (it as MailDisplayFolder).folder.name }).containsExactly("Archive")
    }

    @Test
    fun `shows cached folders and unread counts for accounts that are not open`() = runTest {
        val other = account.copy(id = AccountIdFactory.create(), displayName = "other")
        val cache = mapOf(
            account.id to listOf(DrawerFolderCount(inbox, 3), DrawerFolderCount(archive, 1)),
            other.id to listOf(DrawerFolderCount(inbox, 5)),
        )
        val source = UtDrawerSource { cache[it].orEmpty() }
        source.publish(LiveMailState(listOf(account, other), account.id, listOf(inbox)))

        val open = source(account.id).first().map { it as MailDisplayFolder }
        assertThat(open.map { it.folder.name to it.unreadMessageCount }).containsExactly("Inbox" to 3)
        val closed = source(other.id).first().map { it as MailDisplayFolder }
        assertThat(closed.map { it.folder.name to it.unreadMessageCount }).containsExactly("Inbox" to 5)
        val accounts = source(showUnifiedAccount = false).first().map { it as MailDisplayAccount }
        assertThat(accounts.map { it.unreadMessageCount }).containsExactly(3, 5)
    }

    @Test
    fun `orders the open account's folders as Thunderbird does, with their roles`() = runTest {
        val drafts = MailFolder("[Gmail]/Drafts", "Drafts")
        val tasks = MailFolder("Tasks", "Tasks")
        val extra = MailFolder("New", "New")
        val cache = listOf(
            DrawerFolderCount(inbox, 2),
            DrawerFolderCount(MailFolder(OUTBOX_DRAWER_FOLDER, "Outbox"), 4, type = FolderType.OUTBOX),
            DrawerFolderCount(drafts, 0, type = FolderType.DRAFTS),
            DrawerFolderCount(tasks, 1, topGroup = true),
        )
        val source = UtDrawerSource { cache }
        source.publish(LiveMailState(listOf(account), account.id, listOf(tasks, extra, drafts, inbox)))

        // Inbox, Outbox, the special folders, the top group, then by name; the Outbox is the store's, not the list's.
        val open = source(account.id).first().map { it as MailDisplayFolder }
        assertThat(open.map { it.folder.name to it.unreadMessageCount })
            .containsExactly("Inbox" to 2, "Outbox" to 4, "Drafts" to 0, "Tasks" to 1, "New" to 0)
        assertThat(open.map { it.folder.type }).containsExactly(
            FolderType.INBOX,
            FolderType.OUTBOX,
            FolderType.DRAFTS,
            FolderType.REGULAR,
            FolderType.REGULAR,
        )
        assertThat(open.map { it.isInTopGroup }).containsExactly(false, false, false, true, false)
        // The Outbox's message count is not unread mail: the account's count leaves it out.
        assertThat(source(showUnifiedAccount = false).first().single().unreadMessageCount).isEqualTo(3)
        val outbox = open[1].folder.id
        assertThat(source.folder(account.id, outbox)?.id).isEqualTo(OUTBOX_DRAWER_FOLDER)
    }

    @Test
    fun `nests folders on the server's delimiter`() = runTest {
        val names = listOf("Work", "Work.Projects", "Work.Projects.Alpha")
        val counts = object : DrawerFolderCounts {
            override fun folders(account: AccountId) = names.map { DrawerFolderCount(MailFolder(it, it), 0) }
            override fun pathDelimiter(account: AccountId) = "."
        }
        val source = UtDrawerSource(counts = counts)
        source.publish(LiveMailState(listOf(account), account.id, names.map { MailFolder(it, it) }))

        val open = source(account.id).first().map { it as MailDisplayFolder }
        assertThat(open.map { it.pathDelimiter }.distinct()).containsExactly(".")
        assertThat(open.map { it.folder.name }).containsExactly("Work", "Work.Projects", "Work.Projects.Alpha")
    }

    @Test
    fun `accounts take Thunderbird's monogram, or the profile's avatar and colour`() = runTest {
        val named = account.copy(displayName = "Test Account")
        val source = UtDrawerSource()
        source.publish(LiveMailState(listOf(named), named.id, listOf(inbox)))
        val shown = source(showUnifiedAccount = false).first().single() as MailDisplayAccount
        assertThat(shown.avatar).isEqualTo(Avatar.Monogram(named.id, "TE"))

        val profiles = FakeAccountProfiles(AccountProfile(named.id, "Profile", 0x123456, Avatar.Icon(named.id, "star")))
        val profiled = UtDrawerSource(profiles = profiles)
        profiled.publish(LiveMailState(listOf(named), named.id, listOf(inbox)))
        val withProfile = profiled(showUnifiedAccount = false).first().single() as MailDisplayAccount
        assertThat(withProfile.name).isEqualTo("Profile")
        assertThat(withProfile.color).isEqualTo(0x123456)
        assertThat(withProfile.avatar).isEqualTo(Avatar.Icon(named.id, "star"))
    }

    private class FakeAccountProfiles(private val profile: AccountProfile) : AccountProfileRepository {
        override fun getAll(): Flow<List<AccountProfile>> = flowOf(listOf(profile))
        override fun getById(id: AccountId): Flow<AccountProfile?> = flowOf(profile.takeIf { it.id == id })
        override suspend fun update(accountProfile: AccountProfile) = Unit
    }

    @Test
    fun `leaves out folders the user hid`() = runTest {
        val hidden = MailFolder("Notes", "Notes")
        val cache = listOf(DrawerFolderCount(inbox, 2), DrawerFolderCount(hidden, 3, hidden = true))
        val source = UtDrawerSource { cache }
        source.publish(LiveMailState(listOf(account), account.id, listOf(hidden, inbox)))

        val open = source(account.id).first().map { it as MailDisplayFolder }
        assertThat(open.map { it.folder.name }).containsExactly("Inbox")
    }

    @Test
    fun `starred counts reach the folder, account and unified rows`() = runTest {
        val other = account.copy(id = AccountIdFactory.create(), displayName = "other")
        val cache = mapOf(
            account.id to listOf(DrawerFolderCount(inbox, 3, starred = 2), DrawerFolderCount(archive, 1, starred = 4)),
            other.id to listOf(DrawerFolderCount(inbox, 5, starred = 7)),
        )
        val source = UtDrawerSource { cache[it].orEmpty() }
        source.publish(LiveMailState(listOf(account, other), account.id, listOf(inbox)))

        val folders = source(account.id).first().map { it as MailDisplayFolder }
        assertThat(folders.map { it.folder.name to it.starredMessageCount }).containsExactly("Inbox" to 2)
        val accounts = source(showUnifiedAccount = true).first()
        assertThat(accounts.map { it.starredMessageCount }).containsExactly(9, 2, 7)
        val unified = source(UnifiedAccountId).first().single() as UnifiedDisplayFolder
        assertThat(unified.starredMessageCount).isEqualTo(9)
    }

    @Test
    fun `the drawer config follows the stored settings`() = runTest {
        val path = directory.root.toPath().resolve("general-settings")
        val preferences = UtGeneralPreferences(path)
        val source = UtDrawerSource(preferences = preferences)
        assertThat(source.loadDrawerConfigFlow().first())
            .isEqualTo(DrawerConfig(showUnifiedFolders = true, showStarredCount = false, expandAllFolder = false))

        source.writeDrawerConfig(
            DrawerConfig(showUnifiedFolders = false, showStarredCount = true, expandAllFolder = true),
        )

        assertThat(preferences.drawer.value).isEqualTo(UtDrawerSettings(false, true, true))
        assertThat(source.loadDrawerConfigFlow().first())
            .isEqualTo(DrawerConfig(showUnifiedFolders = false, showStarredCount = true, expandAllFolder = true))
        assertThat(UtGeneralPreferences(path).drawer.value).isEqualTo(UtDrawerSettings(false, true, true))
    }

    @Test
    fun `turns drawer sync requests into refresh requests`() = runTest(UnconfinedTestDispatcher()) {
        val source = UtDrawerSource()
        val all = async { source.refreshRequests.first() }
        source().first()
        assertThat(all.await()).isNull()

        val one = async { source.refreshRequests.first() }
        source.syncAccount(account.id).first()
        assertThat(one.await()).isEqualTo(account.id)
    }
}
