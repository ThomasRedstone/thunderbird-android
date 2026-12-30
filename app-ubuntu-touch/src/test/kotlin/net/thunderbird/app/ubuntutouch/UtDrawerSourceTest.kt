package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import net.thunderbird.app.ubuntutouch.settings.UtDrawerSettings
import net.thunderbird.app.ubuntutouch.settings.UtGeneralPreferences
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.account.UnifiedAccountId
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
        assertThat(folders.map { it.isInTopGroup }).containsExactly(true, false)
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
    fun `keeps the cached display order for the open account`() = runTest {
        val drafts = MailFolder("[Gmail]/Drafts", "Drafts")
        val tasks = MailFolder(".Tasks", ".Tasks")
        val extra = MailFolder("New", "New")
        val cache = listOf(DrawerFolderCount(inbox, 2), DrawerFolderCount(drafts, 0), DrawerFolderCount(tasks, 1))
        val source = UtDrawerSource { cache }
        source.publish(LiveMailState(listOf(account), account.id, listOf(tasks, extra, drafts, inbox)))

        val open = source(account.id).first().map { it as MailDisplayFolder }
        assertThat(open.map { it.folder.name to it.unreadMessageCount })
            .containsExactly("Inbox" to 2, "Drafts" to 0, ".Tasks" to 1, "New" to 0)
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
