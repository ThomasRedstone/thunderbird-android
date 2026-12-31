package net.thunderbird.app.ubuntutouch

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import assertk.assertThat
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.thunderbird.app.ubuntutouch.ui.LiveMailViewModel
import net.thunderbird.app.ubuntutouch.ui.MailApplicationScreen
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import net.thunderbird.components.ui.testing.ComposeUiTestScope
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Escape is the app's back. As Thunderbird's back (`MessageHomeActivity.handleOnBackPressed`), it first closes an open
 * drawer; with the drawer closed, back from an account's Inbox opens the unified inbox when there are two accounts.
 */
@OptIn(ExperimentalTestApi::class)
class MailboxEscapeTest : ComposeUiTestHarness() {
    @get:Rule val koin = DrawerKoinRule()

    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `escape closes the open drawer first, then goes back from the account's inbox`() = runComposeTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
            repeat(2) { manager.createWithPasswords(account(it), AccountPasswords("fixture", "fixture")) }
            setContent {
                val scope = rememberCoroutineScope()
                val lifecycle = remember { MailWindowLifecycle(scope) }
                ThunderbirdBoltTheme {
                    MailApplicationScreen(
                        createMailbox = { LiveMailViewModel(manager, EscapeRepository()) },
                        createComposer = { error("Composer should not open") },
                        lifecycle = lifecycle,
                    )
                }
            }
            // the first account opens on its Inbox
            awaitShown("In the first account")
            onNodeWithContentDescription("Open navigation").performClick()
            waitForIdle()
            // the drawer is out: its Settings entry is on screen (closed, it has no box); focused, Escape has a target
            assertThat(shown("Settings")).isTrue()

            onNodeWithText("Settings").requestFocus().performKeyInput { pressKey(Key.Escape) }
            waitForIdle()
            assertThat(shown("Settings")).isFalse()
            assertThat(shown("In the second account")).isFalse()
            assertThat(shown("In the first account")).isTrue()

            onNodeWithText("In the first account", substring = true).requestFocus()
                .performKeyInput { pressKey(Key.Escape) }
            awaitShown("In the second account")
        }
    }

    /** Whether one node with [text] is on screen: a closed drawer's items may be composed but off screen. */
    private fun ComposeUiTestScope.shown(text: String): Boolean =
        runCatching { onNodeWithText(text, substring = true).isDisplayed() }.getOrDefault(false)

    private suspend fun ComposeUiTestScope.awaitShown(text: String) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!shown(text)) {
            check(System.nanoTime() < deadline) { "Mailbox did not show $text" }
            waitForIdle()
            withContext(Dispatchers.IO) { delay(10) }
        }
    }

    private fun account(index: Int): UtMailAccount {
        val settings = ServerSettings(
            "imap",
            "localhost",
            993,
            ConnectionSecurity.SSL_TLS_REQUIRED,
            AuthType.PLAIN,
            "fixture$index",
            null,
            null,
        )
        return UtMailAccount(
            AccountIdFactory.create(),
            "Fixture ${index + 1}",
            "fixture$index@example.invalid",
            settings,
            settings.copy(type = "smtp", port = 465),
            UUID.randomUUID().toString(),
        )
    }
}

/** Every account has an Inbox holding one message; the first account created is listed first. */
private class EscapeRepository : LiveMailRepository {
    private val inbox = MailFolder("INBOX", "Inbox")
    private val seen = mutableListOf<AccountId>()
    override fun folders(account: AccountId) = listOf(inbox)
    override fun messages(account: AccountId, folder: String): List<MailSummary> {
        if (account !in seen) seen += account
        val which = if (seen.indexOf(account) == 0) "first" else "second"
        return listOf(MailSummary("1", "In the $which account", "Sender", true))
    }
    override fun content(account: AccountId, folder: String, uid: String) =
        MailContent(messages(account, folder).single(), "Body", true)
    override fun refresh(account: AccountId, folder: String?) = Unit
    override fun download(account: AccountId, folder: String, uid: String) = Unit
}
