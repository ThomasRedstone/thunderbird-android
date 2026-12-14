package net.thunderbird.app.ubuntutouch

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.isEqualTo
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.io.File
import java.util.UUID
import javax.imageio.ImageIO
import net.thunderbird.app.ubuntutouch.ui.LiveMailEvent
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.loadKoinModules
import org.koin.dsl.module

class MailNavigationDrawerTest : ComposeUiTestHarness() {
    @get:Rule
    val koin = DrawerKoinRule()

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
        loadKoinModules(module { single { UtDrawerSource(counts) } })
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
}
