package net.thunderbird.app.ubuntutouch

import app.k9mail.feature.account.common.domain.entity.Account
import app.k9mail.feature.account.common.domain.entity.AccountOptions
import app.k9mail.feature.account.common.domain.entity.SpecialFolderOption
import app.k9mail.feature.account.common.domain.entity.SpecialFolderSettings
import app.k9mail.feature.account.setup.AccountSetupExternalContract.AccountCreator
import app.k9mail.feature.account.setup.AccountSetupExternalContract.AccountCreator.AccountCreatorResult
import app.k9mail.feature.account.setup.domain.entity.EmailCheckFrequency
import app.k9mail.feature.onboarding.migration.api.OnboardingMigrationManager
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mail.folders.FolderServerId
import com.fsck.k9.mail.folders.RemoteFolder
import kotlinx.coroutines.runBlocking
import net.thunderbird.app.ubuntutouch.settings.UtAccountNotificationSettings
import net.thunderbird.app.ubuntutouch.settings.UtAccountSyncSettings
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.common.provider.AppNameProvider
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.koin.core.Koin
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module

class UtAccountSetupDiModuleTest {
    @get:Rule val directory = TemporaryFolder()

    private var database: MailDatabase? = null

    @After
    fun tearDown() {
        stopKoin()
        database?.close()
    }

    private fun koin(): Koin {
        val db = MailDatabase(directory.root.toPath().resolve("mail.sqlite")).also { database = it }
        return startKoin {
            modules(
                module {
                    single<Logger> { silentEngineLogger }
                    single { OAuthProviderRegistry() }
                    single { UtAccountManager(AccountSettingsStorage(db), FakeCredentialStore(), get()) }
                    single { UtMessageStoreProvider(directory.root.toPath(), silentEngineLogger) }
                    single { db }
                    single { UtAccountSyncSettings(get()) }
                    single { UtAccountNotificationSettings(get()) }
                    single { UtIdentityStore(get()) }
                    single { SentCopyStore(get(), get()) }
                    single<OAuthBrowser> { OAuthBrowser { error("No browser in this test") } }
                    single { OAuthTokenClient(OAuthTokenHttp { _, _ -> error("No token endpoint in this test") }) }
                    single<OAuthIdentityVerifier> { OAuthIdentityVerifier { _, _ -> throw OAuthIdentityException() } }
                },
                utAccountSetupDiModule,
            )
        }.koin
    }

    @Test
    fun `every wizard and onboarding view model resolves`() {
        val koin = koin()
        WIZARD_VIEW_MODELS.forEach { name -> koin.get<Any>(Class.forName(name).kotlin) }
        koin.get<OnboardingMigrationManager>()
        koin.get<AppNameProvider>()
    }

    @Test
    fun `a wizard password account is saved with its passwords in the credential store`() = runBlocking {
        val koin = koin()
        val id = AccountIdFactory.create()
        val result = koin.get<AccountCreator>().createAccount(
            Account(
                id = id,
                emailAddress = "user@example.invalid",
                incomingServerSettings = server("imap", 993, "incoming-secret"),
                outgoingServerSettings = server("smtp", 465, "outgoing-secret"),
                authorizationState = null,
                specialFolderSettings = null,
                options = AccountOptions("Work", "User", null, 15, 25, false),
            ),
        )

        assertThat(result).isEqualTo(AccountCreatorResult.Success(id))
        val manager = koin.get<UtAccountManager>()
        val saved = checkNotNull(manager.findById(id))
        assertThat(saved.displayName).isEqualTo("Work")
        assertThat(saved.incoming.password).isNull()
        assertThat(saved.outgoing.password).isNull()
        assertThat(manager.passwords(id).incoming).isEqualTo("incoming-secret")
        assertThat(manager.passwords(id).outgoing).isEqualTo("outgoing-secret")
    }

    @Test
    fun `the check frequency chosen in the wizard is stored, whether the default or manual`() = runBlocking<Unit> {
        val koin = koin()
        val chosen = listOf(EmailCheckFrequency.DEFAULT, EmailCheckFrequency.MANUAL).associateBy {
            AccountIdFactory.create()
        }

        chosen.forEach { (id, frequency) ->
            val result = koin.get<AccountCreator>().createAccount(
                Account(
                    id = id,
                    emailAddress = "user@example.invalid",
                    incomingServerSettings = server("imap", 993, "incoming-secret"),
                    outgoingServerSettings = server("smtp", 465, "outgoing-secret"),
                    authorizationState = null,
                    specialFolderSettings = null,
                    options = AccountOptions("Work", "User", null, frequency.minutes, 25, false),
                ),
            )
            assertThat(result).isEqualTo(AccountCreatorResult.Success(id))
        }

        val stored = koin.get<MailDatabase>().query("SELECT account,interval_minutes FROM account_sync", read = {
            getText(0) to getLong(1).toInt()
        }).toMap()
        assertThat(stored).isEqualTo(chosen.entries.associate { (id, frequency) -> id.toString() to frequency.minutes })
        assertThat(stored.values.sorted()).isEqualTo(listOf(-1, 15))
    }

    @Test
    fun `an OAuth account without a completed sign-in is refused`() = runBlocking {
        val koin = koin()
        val result = koin.get<AccountCreator>().createAccount(
            Account(
                id = AccountIdFactory.create(),
                emailAddress = "user@example.invalid",
                incomingServerSettings = server("imap", 993, null).copy(authenticationType = AuthType.XOAUTH2),
                outgoingServerSettings = server("smtp", 465, null).copy(authenticationType = AuthType.XOAUTH2),
                authorizationState = null,
                specialFolderSettings = null,
                options = AccountOptions("Work", "User", null, 15, 25, false),
            ),
        )

        assertThat(result).isInstanceOf(AccountCreatorResult.Error::class)
        assertThat(koin.get<UtAccountManager>().findAll().size).isEqualTo(0)
    }

    @Test
    fun `wizard options reach the stores the settings screens read`() = runBlocking<Unit> {
        val koin = koin()
        val id = AccountIdFactory.create()
        val folders = SpecialFolderSettings(
            archiveSpecialFolderOption = SpecialFolderOption.Regular(
                RemoteFolder(FolderServerId("Old"), "Old", FolderType.REGULAR),
            ),
            draftsSpecialFolderOption = SpecialFolderOption.Special(
                true,
                RemoteFolder(FolderServerId("Drafts"), "Drafts", FolderType.DRAFTS),
            ),
            sentSpecialFolderOption = SpecialFolderOption.Regular(
                RemoteFolder(FolderServerId("Out"), "Out", FolderType.REGULAR),
            ),
            spamSpecialFolderOption = SpecialFolderOption.None(isAutomatic = true),
            trashSpecialFolderOption = SpecialFolderOption.None(isAutomatic = false),
        )

        val result = koin.get<AccountCreator>().createAccount(
            Account(
                id = id,
                emailAddress = "user@example.invalid",
                incomingServerSettings = server("imap", 993, "incoming-secret"),
                outgoingServerSettings = server("smtp", 465, "outgoing-secret"),
                authorizationState = null,
                specialFolderSettings = folders,
                options = AccountOptions("Work", "Sender Name", "-- \nSender", 60, 25, false),
            ),
        )

        assertThat(result).isEqualTo(AccountCreatorResult.Success(id))
        val saved = checkNotNull(koin.get<UtAccountManager>().findById(id))
        assertThat(saved.displayName).isEqualTo("Work")
        assertThat(koin.get<UtAccountSyncSettings>().intervalMinutes(id)).isEqualTo(60)
        assertThat(koin.get<UtAccountNotificationSettings>().isEnabled(id)).isEqualTo(false)
        val identity = koin.get<UtIdentityStore>().list(saved).single().identity
        assertThat(identity.name).isEqualTo("Sender Name")
        assertThat(identity.signature).isEqualTo("-- \nSender")
        assertThat(identity.signatureUse).isEqualTo(true)
        val rows = koin.get<MailDatabase>().query(
            "SELECT role,folder FROM folder_roles WHERE account=?",
            id.toString(),
        ) {
            getText(0) to getText(1)
        }.toMap()
        assertThat(rows).isEqualTo(mapOf("ARCHIVE" to "Old", "TRASH" to NO_FOLDER))
        assertThat(koin.get<SentCopyStore>().choice(id)).isEqualTo("Out")
    }

    private fun server(type: String, port: Int, password: String?) = ServerSettings(
        type,
        "mail.example.invalid",
        port,
        ConnectionSecurity.SSL_TLS_REQUIRED,
        AuthType.PLAIN,
        "user@example.invalid",
        password,
        null,
    )

    private companion object {
        val WIZARD_VIEW_MODELS = listOf(
            "app.k9mail.feature.account.setup.ui.autodiscovery.AccountAutoDiscoveryViewModel",
            "app.k9mail.feature.account.setup.ui.specialfolders.SpecialFoldersViewModel",
            "app.k9mail.feature.account.setup.ui.options.display.DisplayOptionsViewModel",
            "app.k9mail.feature.account.setup.ui.options.sync.SyncOptionsViewModel",
            "app.k9mail.feature.account.setup.ui.createaccount.CreateAccountViewModel",
            "app.k9mail.feature.account.server.validation.ui.IncomingServerValidationViewModel",
            "app.k9mail.feature.account.server.validation.ui.OutgoingServerValidationViewModel",
            "app.k9mail.feature.account.server.certificate.ui.ServerCertificateErrorViewModel",
            "net.thunderbird.feature.account.server.settings.ui.incoming.IncomingServerSettingsViewModel",
            "net.thunderbird.feature.account.server.settings.ui.outgoing.OutgoingServerSettingsViewModel",
            "app.k9mail.feature.onboarding.permissions.ui.PermissionsViewModel",
        )
    }
}
