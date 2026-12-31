package net.thunderbird.app.ubuntutouch

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.performClick
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.AuthenticationFailedException
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.thunderbird.app.ubuntutouch.ui.LiveMailViewModel
import net.thunderbird.app.ubuntutouch.ui.MailApplicationScreen
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import net.thunderbird.components.ui.testing.ComposeUiTestScope
import net.thunderbird.core.common.exception.MessagingException
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A server that rejects the saved password sends the user to Thunderbird's incoming server editor. */
class PasswordRejectedRoutingTest : ComposeUiTestHarness() {
    @get:Rule val koin = DrawerKoinRule()

    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `rejected password offers the incoming server editor of that account`() = runComposeTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
            val account = account()
            manager.createWithPasswords(account, AccountPasswords("stale-fixture", "stale-fixture"))
            showApp(manager, RejectingRepository(AuthenticationFailedException("rejected")))

            awaitSync()
            onNodeWithContentDescription("Sync").performClick()
            awaitText("Update password")
            onNodeWithText("Update password").performClick()
            awaitText("incoming server of ${account.id}")
        }
    }

    @Test
    fun `other sync failures do not offer a password update`() = runComposeTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
            manager.createWithPasswords(account(), AccountPasswords("stale-fixture", "stale-fixture"))
            showApp(manager, RejectingRepository(MessagingException("connection reset")))

            awaitSync()
            onNodeWithContentDescription("Sync").performClick()
            awaitText(
                "Unable to complete the operation. Cached mail is retained. Check connection and account settings.",
            )
            onNodeWithText("Update password").assertDoesNotExist()
        }
    }

    private fun ComposeUiTestScope.showApp(manager: UtAccountManager, repository: LiveMailRepository) {
        setContent {
            val scope = rememberCoroutineScope()
            val lifecycle = remember { MailWindowLifecycle(scope) }
            ThunderbirdBoltTheme {
                MailApplicationScreen(
                    createMailbox = { LiveMailViewModel(manager, repository) },
                    createComposer = { error("Composer should not open") },
                    lifecycle = lifecycle,
                    settings = { _, fixPasswordOf, _ -> TextBodyLarge("incoming server of $fixPasswordOf") },
                )
            }
        }
    }

    /** The account opens on its Inbox; its top bar's Sync is enabled once the start-up sync has settled. */
    private suspend fun ComposeUiTestScope.awaitSync() {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (runCatching { onNodeWithContentDescription("Sync").assertIsEnabled() }.isFailure) {
            check(System.nanoTime() < deadline) { "Screen did not show an enabled Sync" }
            waitForIdle()
            withContext(Dispatchers.IO) { delay(10) }
        }
    }

    private suspend fun ComposeUiTestScope.awaitText(text: String) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (runCatching { onNodeWithText(text).fetchSemanticsNode() }.isFailure) {
            check(System.nanoTime() < deadline) { "Screen did not show $text" }
            waitForIdle()
            withContext(Dispatchers.IO) { delay(10) }
        }
    }

    private fun account() = UtMailAccount(
        AccountIdFactory.create(),
        "Fixture",
        "fixture@example.invalid",
        server("imap", 993),
        server("smtp", 465),
        UUID.randomUUID().toString(),
    )

    private fun server(type: String, port: Int) =
        ServerSettings(
            type,
            "localhost",
            port,
            ConnectionSecurity.SSL_TLS_REQUIRED,
            AuthType.PLAIN,
            "fixture",
            null,
            null,
        )
}

private class RejectingRepository(private val failure: Exception) : LiveMailRepository {
    override fun folders(account: AccountId) = emptyList<MailFolder>()
    override fun messages(account: AccountId, folder: String) = emptyList<MailSummary>()
    override fun content(account: AccountId, folder: String, uid: String): MailContent = error("No cached message")
    override fun refresh(account: AccountId, folder: String?) = throw failure
    override fun download(account: AccountId, folder: String, uid: String) = Unit
}
