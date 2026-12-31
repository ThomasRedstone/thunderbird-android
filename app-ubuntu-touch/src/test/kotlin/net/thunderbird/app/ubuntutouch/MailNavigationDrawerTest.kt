package net.thunderbird.app.ubuntutouch

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.io.File
import java.util.UUID
import javax.imageio.ImageIO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.thunderbird.app.ubuntutouch.settings.UtGeneralPreferences
import net.thunderbird.app.ubuntutouch.ui.LiveMailEvent
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import net.thunderbird.components.ui.testing.ComposeUiTestScope
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.folder.FolderType
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.koin.core.context.loadKoinModules
import org.koin.dsl.module

class MailNavigationDrawerTest : ComposeUiTestHarness() {
    @get:Rule
    val koin = DrawerKoinRule()

    @get:Rule
    val directory = TemporaryFolder()

    @Test
    fun `Thunderbird drawer opens a folder from the selected cached account`() = runComposeTest {
        val account = fixtureAccount()
        val folder = MailFolder("Archive", "Archive")
        val state = LiveMailState(
            accounts = listOf(account),
            account = account.id,
            folders = listOf(MailFolder("INBOX", "Inbox"), folder),
        )
        var selected: LiveMailEvent? = null

        setContent {
            ThunderbirdBoltTheme {
                Box(Modifier.fillMaxSize().testTag("root")) {
                    MailNavigationDrawer(state, { selected = it }, {}) { openDrawer ->
                        ButtonText("Menu", openDrawer)
                    }
                }
            }
        }

        onNodeWithText("Menu").performClick()
        waitForIdle()
        System.getenv("UT_SHOT_DIR")?.let { dir ->
            ImageIO.write(onNodeWithTag("root").captureToImage().toAwtImage(), "png", File(dir, "drawer-populated.png"))
        }
        onNodeWithText("Archive").performClick()
        waitForIdle()

        assertThat(selected).isEqualTo(LiveMailEvent.OpenFolder(folder))
    }

    @Test
    fun `Thunderbird drawer opens a cached folder of an account that is not open`() = runComposeTest {
        val account = fixtureAccount()
        val folder = MailFolder("Archive", "Archive")
        val counts = DrawerFolderCounts { id ->
            if (id ==
                account.id
            ) {
                listOf(DrawerFolderCount(MailFolder("INBOX", "Inbox"), 0), DrawerFolderCount(folder, 0))
            } else {
                emptyList()
            }
        }
        loadKoinModules(module { single { UtDrawerSource(counts = counts) } })
        val events = mutableListOf<LiveMailEvent>()

        setContent {
            ThunderbirdBoltTheme {
                MailNavigationDrawer(LiveMailState(accounts = listOf(account)), { events += it }, {}) { openDrawer ->
                    ButtonText("Menu", openDrawer)
                }
            }
        }

        onNodeWithText("Menu").performClick()
        waitForIdle()
        onNodeWithText("Archive").performClick()
        waitForIdle()

        assertThat(events.last()).isEqualTo(LiveMailEvent.OpenAccount(account.id, folder = folder))
    }

    @Test
    fun `Thunderbird drawer opens the Outbox page and nests folders on the server's delimiter`() = runComposeTest {
        val account = fixtureAccount()
        val names = listOf("Work", "Work.Projects", "Work.Projects.Alpha")
        val counts = object : DrawerFolderCounts {
            override fun folders(account: AccountId) = listOf(
                DrawerFolderCount(MailFolder("INBOX", "Inbox"), 0, type = FolderType.INBOX),
                DrawerFolderCount(MailFolder(OUTBOX_DRAWER_FOLDER, "Outbox"), 1, type = FolderType.OUTBOX),
            ) + names.map { DrawerFolderCount(MailFolder(it, it), 0) }

            override fun pathDelimiter(account: AccountId) = "."
        }
        loadKoinModules(module { single { UtDrawerSource(counts = counts) } })
        val events = mutableListOf<LiveMailEvent>()
        var outbox: AccountId? = null
        val state = LiveMailState(
            accounts = listOf(account),
            account = account.id,
            folders = listOf(MailFolder("INBOX", "Inbox")) + names.map { MailFolder(it, it) },
        )

        setContent {
            ThunderbirdBoltTheme {
                MailNavigationDrawer(state, { events += it }, {}, onOutbox = { outbox = it }) { openDrawer ->
                    ButtonText("Menu", openDrawer)
                }
            }
        }

        onNodeWithText("Menu").performClick()
        waitForIdle()
        // The tree shows the top folder by its last path part; its children stay folded until it is expanded.
        onNodeWithText("Work").assertExists()
        onNodeWithText("Work.Projects").assertDoesNotExist()
        onNodeWithText("Outbox").performClick()
        waitForIdle()

        assertThat(outbox).isEqualTo(account.id)
        assertThat(events).isEmpty()
    }

    @Test
    fun `the drawer highlights the Inbox an account opens on before its folder list loads`() = runComposeTest {
        val account = fixtureAccount()
        val inbox = MailFolder("INBOX", "Inbox")
        val archive = MailFolder("Archive", "Archive")
        val counts = DrawerFolderCounts { id ->
            if (id == account.id) {
                listOf(
                    DrawerFolderCount(inbox, 0, type = FolderType.INBOX),
                    DrawerFolderCount(MailFolder(OUTBOX_DRAWER_FOLDER, "Outbox"), 0, type = FolderType.OUTBOX),
                    DrawerFolderCount(archive, 0),
                )
            } else {
                emptyList()
            }
        }
        val source = UtDrawerSource(counts = counts)
        loadKoinModules(module { single { source } })
        var state by mutableStateOf(LiveMailState(listOf(account)))

        setContent {
            ThunderbirdBoltTheme {
                MailNavigationDrawer(state, {}, {}) { openDrawer -> ButtonText("Menu", openDrawer) }
            }
        }
        // The drawer first shows the stored folders; the account then opens on its Inbox a moment before the mailbox
        // has listed its folders, as at startup.
        awaitDrawer { drawerFolders(source, account.id).size == 3 }
        val stored = drawerFolders(source, account.id)
        state = state.copy(account = account.id, folder = inbox)
        awaitDrawer { drawerFolders(source, account.id) != stored }
        state = state.copy(folders = listOf(inbox, archive))
        awaitDrawer { drawerFolders(source, account.id).size == 3 }
        onNodeWithText("Menu").performClick()
        waitForIdle()

        onNodeWithText("Inbox").assertIsSelected()
        onNodeWithText("Outbox").assertIsNotSelected()
    }

    @Test
    fun `starred counts show in the drawer while the setting is on`() = runComposeTest {
        openDrawer(showStarredCount = true)

        onNodeWithText("7").assertExists()
    }

    @Test
    fun `starred counts stay out of the drawer while the setting is off`() = runComposeTest {
        openDrawer(showStarredCount = false)

        onNodeWithText("7").assertDoesNotExist()
    }

    private fun drawerFolders(source: UtDrawerSource, accountId: AccountId) = runBlocking { source(accountId).first() }

    /** The drawer source publishes off the UI thread; waits for [published], then for the drawer to take it. */
    private fun ComposeUiTestScope.awaitDrawer(published: () -> Boolean) {
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (!published()) {
            check(System.currentTimeMillis() < deadline) { "the drawer source did not publish in time" }
            waitForIdle()
            Thread.sleep(POLL_MS)
        }
        waitForIdle()
    }

    private fun ComposeUiTestScope.openDrawer(showStarredCount: Boolean) {
        val account = fixtureAccount()
        val inbox = MailFolder("INBOX", "Inbox")
        val archive = MailFolder("Archive", "Archive")
        // Two folders so the account row (7 + 5 = 12) never repeats a folder count.
        val counts = DrawerFolderCounts { id ->
            if (id == account.id) {
                listOf(DrawerFolderCount(inbox, unread = 0, starred = 7), DrawerFolderCount(archive, 0, starred = 5))
            } else {
                emptyList()
            }
        }
        val preferences = UtGeneralPreferences(directory.root.toPath().resolve("general-settings"))
        preferences.setDrawer(preferences.drawer.value.copy(showStarredCount = showStarredCount))
        loadKoinModules(module { single { UtDrawerSource(preferences, counts = counts) } })
        setContent {
            ThunderbirdBoltTheme {
                MailNavigationDrawer(
                    LiveMailState(listOf(account), account.id, listOf(inbox, archive)),
                    {},
                    {},
                ) { open -> ButtonText("Menu", open) }
            }
        }
        onNodeWithText("Menu").performClick()
        waitForIdle()
    }

    private fun fixtureAccount(): UtMailAccount {
        val settings = ServerSettings(
            "imap",
            "localhost",
            993,
            ConnectionSecurity.SSL_TLS_REQUIRED,
            AuthType.PLAIN,
            "fixture",
            null,
            null,
        )
        return UtMailAccount(
            AccountIdFactory.create(),
            "Fixture account",
            "fixture@example.invalid",
            settings,
            settings.copy(type = "smtp", port = 465),
            UUID.randomUUID().toString(),
        )
    }

    private companion object {
        const val WAIT_MS = 5_000L
        const val POLL_MS = 10L
    }
}
