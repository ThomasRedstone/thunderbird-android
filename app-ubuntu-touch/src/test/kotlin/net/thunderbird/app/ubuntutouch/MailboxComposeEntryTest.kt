package net.thunderbird.app.ubuntutouch

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.isEqualTo
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.thunderbird.app.ubuntutouch.ui.ComposerViewModel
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
 * As in Thunderbird, Write on the message list opens the composer for the open account at once (no hub page first),
 * and the Outbox, which used to sit on that hub, is in the list's overflow menu.
 */
class MailboxComposeEntryTest : ComposeUiTestHarness() {
    @get:Rule val koin = DrawerKoinRule()

    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `Write opens a new message for the open account and back returns to the list`() = runComposeTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val (manager, store) = app(database)
            val account = manager.findAll().single().id
            onNodeWithContentDescription("Write message").performClick()
            awaitShown("Compose")
            onNodeWithContentDescription("To").assertExists()
            onNodeWithText("New message").assertDoesNotExist()
            assertThat(store.list(account).map { it.state }).isEqualTo(listOf(OutgoingState.DRAFT))

            onNodeWithContentDescription("Back").performClick()
            awaitShown(LISTED)
            // nothing was typed, so the message is dropped, as Thunderbird drops an empty one
            assertThat(store.list(account)).isEqualTo(emptyList())
        }
    }

    @Test
    fun `the Outbox is in the message list's overflow menu`() = runComposeTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            app(database)
            onNodeWithContentDescription("More options").performClick()
            onNodeWithText("Outbox").performClick()
            awaitShown("No drafts or outgoing messages")
            onNodeWithText("Outbox").assertExists()
            onNodeWithText("Sent folder settings").assertExists()
        }
    }

    private suspend fun ComposeUiTestScope.app(database: MailDatabase): Pair<UtAccountManager, OutgoingMailStore> {
        val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
        manager.createWithPasswords(account(), AccountPasswords("fixture", "fixture"))
        val store = OutgoingMailStore(database)
        setContent {
            val scope = rememberCoroutineScope()
            val lifecycle = remember { MailWindowLifecycle(scope) }
            ThunderbirdBoltTheme {
                MailApplicationScreen(
                    createMailbox = { LiveMailViewModel(manager, EntryRepository()) },
                    createComposer = {
                        ComposerViewModel(manager, store, FakeComposerOutbox(store) { error("Nothing is sent") })
                    },
                    lifecycle = lifecycle,
                )
            }
        }
        awaitShown(LISTED)
        return manager to store
    }

    private suspend fun ComposeUiTestScope.awaitShown(text: String) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (runCatching { onNodeWithText(text, substring = true).fetchSemanticsNode() }.isFailure) {
            check(System.nanoTime() < deadline) { "The app did not show $text" }
            waitForIdle()
            withContext(Dispatchers.IO) { delay(10) }
        }
    }

    private fun account(): UtMailAccount {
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
        const val LISTED = "Listed message"
    }
}

private class EntryRepository : LiveMailRepository {
    private val inbox = MailFolder("INBOX", "Inbox")
    private val summary = MailSummary("1", "Listed message", "Sender", true)
    override fun folders(account: AccountId) = listOf(inbox)
    override fun messages(account: AccountId, folder: String) = listOf(summary)
    override fun content(account: AccountId, folder: String, uid: String) = MailContent(summary, "Body", true)
    override fun refresh(account: AccountId, folder: String?) = Unit
    override fun download(account: AccountId, folder: String, uid: String) = Unit
}
