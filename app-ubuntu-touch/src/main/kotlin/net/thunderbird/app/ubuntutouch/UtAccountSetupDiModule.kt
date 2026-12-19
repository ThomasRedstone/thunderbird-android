package net.thunderbird.app.ubuntutouch

import app.k9mail.autodiscovery.api.AutoDiscovery
import app.k9mail.core.android.permissions.Permission
import app.k9mail.core.android.permissions.PermissionChecker
import app.k9mail.core.android.permissions.PermissionState
import app.k9mail.feature.account.common.AccountCommonExternalContract.AccountStateLoader
import app.k9mail.feature.account.common.domain.entity.Account
import app.k9mail.feature.account.edit.AccountEditExternalContract.AccountServerSettingsUpdater
import app.k9mail.feature.account.edit.featureAccountEditDiModule
import app.k9mail.feature.account.oauth.OAuthSignInHost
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
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.thunderbird.app.ubuntutouch.ui.UtOnboardingMigrationManager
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
internal class UtAccountCreator(
    private val manager: UtAccountManager,
    private val providers: OAuthProviderRegistry = OAuthProviderRegistry(),
    private val oauth: UtWizardOAuthHost? = null,
    private val identity: OAuthIdentityVerifier = OAuthIdentityVerifier { _, _ -> throw OAuthIdentityException() },
    private val options: UtWizardOptions? = null,
) : AccountCreator {
    override suspend fun createAccount(account: Account): AccountCreatorResult = withContext(Dispatchers.IO) {
        val incoming = account.incomingServerSettings
        val outgoing = account.outgoingServerSettings
        if (incoming.authenticationType == AuthType.XOAUTH2 || outgoing.authenticationType == AuthType.XOAUTH2) {
            return@withContext createWithOAuth(account)
        }
        runCatching {
            val passwords = AccountPasswords(
                incoming.password.orEmpty(),
                outgoing.password ?: incoming.password.orEmpty(),
            )
            val created = UtMailAccount(
                id = account.id,
                displayName = account.labelOrAddress(),
                address = account.emailAddress,
                incoming = incoming.withoutSecrets(),
                outgoing = outgoing.withoutSecrets(),
                credentialKey = UUID.randomUUID().toString(),
            )
            manager.createWithPasswords(created, passwords)
            applyOptions(account, created)
            created.id
        }.fold(
            onSuccess = { AccountCreatorResult.Success(it) },
            onFailure = { AccountCreatorResult.Error(it.message ?: "The account could not be saved.") },
        )
    }

    /** The account already exists here, so a failure keeps the defaults rather than failing the wizard step. */
    private fun applyOptions(wizard: Account, created: UtMailAccount) {
        runCatching { options?.apply(wizard, created) }
    }

    /**
     * Takes the wizard's pending grant by its opaque handle and stores it under the registry's provider. The
     * provider must match both mail servers and the registration the grant came from; scopes and, where the
     * provider has an identity policy, the signed-in identity are checked before anything is written.
     */
    @Suppress("ReturnCount") // Guard clauses, each a distinct message for the wizard.
    private suspend fun createWithOAuth(account: Account): AccountCreatorResult {
        val incoming = account.incomingServerSettings
        val outgoing = account.outgoingServerSettings
        if (incoming.authenticationType != AuthType.XOAUTH2 || outgoing.authenticationType != AuthType.XOAUTH2) {
            return AccountCreatorResult.Error("Use OAuth for both incoming and outgoing mail, or a password for both.")
        }
        val grant = oauth?.take(account.authorizationState)
            ?: return AccountCreatorResult.Error("The sign-in has expired. Go back and sign in again.")
        if (!grant.emailAddress.equals(account.emailAddress, ignoreCase = true)) {
            return AccountCreatorResult.Error("The sign-in was for a different email address. Sign in again.")
        }
        val providerId = providers.providerFor(incoming, outgoing, grant.configuration)
            ?: return AccountCreatorResult.Error("OAuth sign-in isn't set up for these mail servers.")
        return runCatching {
            val candidate = providers.candidate(
                providerId,
                account.labelOrAddress(),
                account.emailAddress,
                existing = null,
                newId = account.id,
            )
            grant.tokens.requireScopes(providers.requiredScopesFor(candidate))
            val verified = providers.identityRequirementFor(candidate)?.let { requirement ->
                identity.verify(requirement.policy, grant.tokens).apply { check(requirement, grant.tokens) }
            }
            manager.createWithOAuth(candidate, grant.tokens, verified)
            manager.cleanupUnusedCredentials()
            applyOptions(account, candidate)
            candidate.id
        }.fold(
            onSuccess = { AccountCreatorResult.Success(it) },
            onFailure = { error ->
                if (error is CancellationException) throw error
                AccountCreatorResult.Error(
                    if (error is OAuthIdentityException) {
                        "The signed-in account doesn't match ${account.emailAddress}."
                    } else {
                        error.message ?: "The account could not be saved."
                    },
                )
            },
        )
    }
}

/** The account label from the wizard (Thunderbird's account name), else the sender name, else the address. */
private fun Account.labelOrAddress(): String =
    options.accountName.ifBlank { options.displayName }.ifBlank { emailAddress }

private fun ServerSettings.withoutSecrets(): ServerSettings = copy(password = null, extra = emptyMap())

/** Bindings Thunderbird's onboarding and account setup wizard expect from their host app. */
internal val utAccountSetupDiModule = module {
    includes(featureAccountSetupDiModule, featureOnboardingMainDiModule, featureAccountEditDiModule)
    single { UtWizardOptions(get(), get(), get(), MailFolderRoleStore(get(), get()), get()) }
    single<AccountCreator> { UtAccountCreator(get(), get(), get(), identity = get(), options = get()) }
    // Thunderbird's edit-server-settings screens read and save through the UT account store.
    single<AccountStateLoader> { UtAccountStateLoader(get()) }
    single<AccountServerSettingsUpdater> { UtAccountServerSettingsUpdater(get()) }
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
    // OAuth sign-in is offered only for providers registered in OAuthProviderRegistry; others use passwords.
    single { UtWizardOAuthHost(get(), get(), get()) }
    single<OAuthSignInHost> { get<UtWizardOAuthHost>() }
    single<OAuthConfigurationFactory> {
        val providers = get<OAuthProviderRegistry>()
        OAuthConfigurationFactory { providers.wizardConfigurations() }
    }
    single<OAuth2TokenProviderFactory> { get<UtWizardOAuthHost>().tokenProviderFactory }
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
