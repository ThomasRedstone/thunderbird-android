package net.thunderbird.app.ubuntutouch

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.performClick
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.thunderbird.app.ubuntutouch.ui.AccountSetupViewModel
import net.thunderbird.app.ubuntutouch.ui.LiveMailViewModel
import net.thunderbird.app.ubuntutouch.ui.MailApplicationScreen
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import net.thunderbird.components.ui.testing.ComposeUiTestScope
import net.thunderbird.core.featureflag.FeatureFlagProvider
import net.thunderbird.core.featureflag.FeatureFlagResult
import net.thunderbird.feature.account.AccountId
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.koin.core.context.GlobalContext
import org.koin.dsl.module

class AccountEntryNavigationTest : ComposeUiTestHarness() {
    @get:Rule val directory = TemporaryFolder()

    private val database by lazy { MailDatabase(directory.root.toPath().resolve("mail.sqlite")) }

    @get:Rule
    val koin = DrawerKoinRule(
        module {
            single { OAuthProviderRegistry() }
            single { UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore(), get()) }
            single<OAuthBrowser> { OAuthBrowser { error("No browser in this test") } }
            single { OAuthTokenClient(OAuthTokenHttp { _, _ -> error("No token endpoint in this test") }) }
            single<OAuthIdentityVerifier> { OAuthIdentityVerifier { _, _ -> throw OAuthIdentityException() } }
            single<FeatureFlagProvider> { UtFeatureFlagProvider { FeatureFlagResult.Enabled } }
        },
        utAccountSetupDiModule,
    )

    @Test
    fun `empty mailbox opens Thunderbird's account setup wizard and returns`() = runComposeTest {
        showApp(hasAccounts = true)

        awaitText("Set up account")
        onNodeWithText("Set up account").performClick()
        awaitText("Next")
        onNodeWithText("Sign in with Thundermail").assertDoesNotExist()
        onNodeWithText("Scan QR code").assertDoesNotExist()
        onNodeWithText("Back").performClick()
        awaitText("Set up account")
    }

    @Test
    fun `first run without accounts starts Thunderbird's onboarding`() = runComposeTest {
        showApp(hasAccounts = false)

        awaitText("Get started")
        onNodeWithText("An open source, privacy-focused and ad-free email app.").assertExists()
        onNodeWithText("Import K-9 settings").assertDoesNotExist()
        onNodeWithText("Get started").performClick()
        awaitText("Next")
    }

    private fun ComposeUiTestScope.showApp(hasAccounts: Boolean) {
        val manager = GlobalContext.get().get<UtAccountManager>()
        setContent {
            val scope = rememberCoroutineScope()
            val lifecycle = remember { MailWindowLifecycle(scope) }
            ThunderbirdBoltTheme {
                MailApplicationScreen(
                    keyboard = null,
                    createAccounts = { AccountSetupViewModel(manager) },
                    createMailbox = { LiveMailViewModel(manager, EmptyMailRepository()) },
                    createComposer = { error("Composer should not open") },
                    lifecycle = lifecycle,
                    hasAccounts = { hasAccounts },
                )
            }
        }
    }

    private suspend fun ComposeUiTestScope.awaitText(text: String) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (runCatching { onNodeWithText(text).fetchSemanticsNode() }.isFailure) {
            check(System.nanoTime() < deadline) { "Account entry did not show $text" }
            waitForIdle()
            withContext(Dispatchers.IO) { delay(10) }
        }
    }
}

private class EmptyMailRepository : LiveMailRepository {
    override fun folders(account: AccountId) = emptyList<MailFolder>()
    override fun messages(account: AccountId, folder: String) = emptyList<MailSummary>()
    override fun content(account: AccountId, folder: String, uid: String): MailContent = error("No cached message")
    override fun refresh(account: AccountId, folder: String?) = Unit
    override fun download(account: AccountId, folder: String, uid: String) = Unit
}
