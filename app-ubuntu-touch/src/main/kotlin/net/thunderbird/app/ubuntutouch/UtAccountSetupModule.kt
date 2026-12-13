package net.thunderbird.app.ubuntutouch

import androidx.compose.runtime.Composable
import app.k9mail.autodiscovery.api.AutoDiscovery
import app.k9mail.core.android.permissions.Permission
import app.k9mail.core.android.permissions.PermissionChecker
import app.k9mail.core.android.permissions.PermissionState
import app.k9mail.feature.account.common.domain.entity.Account
import app.k9mail.feature.account.setup.AccountSetupExternalContract.AccountCreator
import app.k9mail.feature.account.setup.AccountSetupExternalContract.AccountCreator.AccountCreatorResult
import app.k9mail.feature.account.setup.AccountSetupExternalContract.AccountOwnerNameProvider
import app.k9mail.feature.account.setup.featureAccountSetupDiModule
import app.k9mail.feature.onboarding.main.featureOnboardingMainDiModule
import app.k9mail.feature.onboarding.migration.api.OnboardingMigrationManager
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mail.oauth.OAuth2TokenProviderFactory
import com.fsck.k9.mail.ssl.KeyStoreDirectoryProvider
import com.fsck.k9.mail.ssl.LocalKeyStore
import com.fsck.k9.mail.ssl.TrustedSocketFactory
import com.fsck.k9.mail.store.imap.DefaultImapStoreFactory
import com.fsck.k9.mail.store.imap.ImapStoreFactory
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.thunderbird.core.common.oauth.OAuthConfigurationFactory
import net.thunderbird.core.common.provider.AppNameProvider
import net.thunderbird.core.common.provider.BrandNameProvider
import org.koin.core.qualifier.named
import org.koin.dsl.module

private const val APP_NAME = "Thunderbird"

/**
 * Hands an account finished in Thunderbird's setup wizard to the Ubuntu Touch account store.
 *
 * The wizard carries passwords inside [ServerSettings]; the store keeps them in the system keyring,
 * so they are split out here and the saved settings hold no secrets.
 */
internal class UtAccountCreator(private val manager: UtAccountManager) : AccountCreator {
    override suspend fun createAccount(account: Account): AccountCreatorResult = withContext(Dispatchers.IO) {
        val incoming = account.incomingServerSettings
        val outgoing = account.outgoingServerSettings
        if (incoming.authenticationType == AuthType.XOAUTH2 || outgoing.authenticationType == AuthType.XOAUTH2) {
            return@withContext AccountCreatorResult.Error("OAuth sign-in is not available here yet; use a password.")
        }
        runCatching {
            val passwords = AccountPasswords(
                incoming.password.orEmpty(),
                outgoing.password ?: incoming.password.orEmpty(),
            )
            val created = UtMailAccount(
                id = account.id,
                displayName = account.options.displayName.ifBlank { account.emailAddress },
                address = account.emailAddress,
                incoming = incoming.withoutSecrets(),
                outgoing = outgoing.withoutSecrets(),
                credentialKey = UUID.randomUUID().toString(),
            )
            manager.createWithPasswords(created, passwords)
            created.id
        }.fold(
            onSuccess = { AccountCreatorResult.Success(it) },
            onFailure = { AccountCreatorResult.Error(it.message ?: "The account could not be saved.") },
        )
    }
}

private fun ServerSettings.withoutSecrets(): ServerSettings = copy(password = null, extra = emptyMap())

private object UtOnboardingMigrationManager : OnboardingMigrationManager {
    override fun isFeatureIncluded(): Boolean = false

    @Composable
    override fun OnboardingMigrationScreen(
        onQrCodeScan: () -> Unit,
        onThundermailClick: () -> Unit,
        onAddAccount: () -> Unit,
        onImport: () -> Unit,
    ) = Unit
}

/** Bindings Thunderbird's onboarding and account setup wizard expect from their host app. */
internal val utAccountSetupModule = module {
    includes(featureAccountSetupDiModule, featureOnboardingMainDiModule)
    single<AccountCreator> { UtAccountCreator(get()) }
    single<AccountOwnerNameProvider> { AccountOwnerNameProvider { null } }
    single<BrandNameProvider> {
        object : BrandNameProvider {
            override val brandName = APP_NAME
        }
    }
    single<AppNameProvider> {
        object : AppNameProvider {
            override val appName = APP_NAME
        }
    }
    // No OAuth configurations: the wizard offers password sign-in, which Gmail and Zoho accept as app passwords.
    single<OAuthConfigurationFactory> { OAuthConfigurationFactory { emptyMap() } }
    single<OAuth2TokenProviderFactory> {
        OAuth2TokenProviderFactory { error("OAuth is not configured for the setup wizard") }
    }
    single<TrustedSocketFactory> { JvmTrustedSocketFactory() }
    single {
        val directory = mailDatabasePath().resolveSibling("keystore").toFile().apply { mkdirs() }
        LocalKeyStore(KeyStoreDirectoryProvider { directory }, get())
    }
    factory<ImapStoreFactory> { DefaultImapStoreFactory() }
    single(named("ClientInfoAppName")) { APP_NAME }
    single(named("ClientInfoAppVersion")) { currentAppId().substringAfterLast('_') }
    single<List<AutoDiscovery>>(named("extraAutoDiscoveries")) { emptyList() }
    single<OnboardingMigrationManager> { UtOnboardingMigrationManager }
    single<PermissionChecker> {
        object : PermissionChecker {
            override fun checkPermission(permission: Permission) =
                PermissionState.GrantedImplicitly
        }
    }
}
