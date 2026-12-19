package net.thunderbird.app.ubuntutouch

import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.hasSize
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.thunderbird.app.ubuntutouch.ui.LiveMailEvent
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.account.UnifiedAccountId
import net.thunderbird.feature.mail.folder.FolderRole
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.DisplayFolder
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.UnifiedDisplayAccount
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.UnifiedDisplayFolder
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.loadKoinModules
import org.koin.dsl.module

class UnifiedInboxDrawerTest : ComposeUiTestHarness() {
    @get:Rule
    val koin = DrawerKoinRule()

    private val first = account("First")
    private val second = account("Second")
    private val counts = DrawerFolderCounts { id ->
        listOf(
            DrawerFolderCount(MailFolder("INBOX", "Inbox"), if (id == first.id) 2 else 3),
            DrawerFolderCount(MailFolder("Archive", "Archive"), 10),
        )
    }

    @Test
    fun `two accounts get a unified account that sums the inbox unread counts`() = runTest {
        val source = UtDrawerSource(counts = counts)
        source.publish(LiveMailState(listOf(first, second)))

        val accounts = source.invoke(showUnifiedAccount = true).first()

        assertThat(accounts).hasSize(3)
        val unified = accounts.first()
        assertThat(unified).isInstanceOf(UnifiedDisplayAccount::class)
        assertThat(unified.unreadMessageCount).isEqualTo(5)
        assertThat(accounts.drop(1).map { it.id }).containsExactly(first.id, second.id)
    }

    @Test
    fun `a single account gets no unified account`() = runTest {
        val source = UtDrawerSource(counts = counts)
        source.publish(LiveMailState(listOf(first)))

        assertThat(source.invoke(showUnifiedAccount = true).first()).hasSize(1)
    }

    @Test
    fun `the setting can hide the unified account`() = runTest {
        val source = UtDrawerSource(counts = counts)
        source.publish(LiveMailState(listOf(first, second)))

        assertThat(source.invoke(showUnifiedAccount = false).first()).hasSize(2)
    }

    @Test
    fun `the unified account lists one unified inbox folder with the summed unread count`() = runTest {
        val source = UtDrawerSource(counts = counts)
        source.publish(LiveMailState(listOf(first, second)))

        val folders: List<DisplayFolder> = source.invoke(UnifiedAccountId).first()

        val inbox = folders.single() as UnifiedDisplayFolder
        assertThat(inbox.role).isEqualTo(FolderRole.INBOX)
        assertThat(inbox.unreadMessageCount).isEqualTo(5)
    }

    @Test
    fun `picking the unified inbox in the drawer opens the unified list`() = runComposeTest {
        loadKoinModules(module { single { UtDrawerSource(counts = counts) } })
        val events = mutableListOf<LiveMailEvent>()

        setContent {
            ThunderbirdBoltTheme {
                MailNavigationDrawer(LiveMailState(accounts = listOf(first, second)), { events += it }, {}) { open ->
                    ButtonText("Menu", open)
                }
            }
        }

        onNodeWithText("Menu").performClick()
        waitForIdle()
        onNodeWithText("Unified Account").assertExists()
        onNodeWithText("Inbox").performClick()
        waitForIdle()

        assertThat(events.last()).isEqualTo(LiveMailEvent.OpenUnifiedInbox)
    }

    private fun account(name: String): UtMailAccount {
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
            name,
            "${name.lowercase()}@example.invalid",
            settings,
            settings.copy(type = "smtp", port = 465),
            UUID.randomUUID().toString(),
        )
    }
}
