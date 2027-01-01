package net.thunderbird.app.ubuntutouch.settings

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.thunderbird.app.ubuntutouch.AccountPasswords
import net.thunderbird.app.ubuntutouch.AccountSettingsStorage
import net.thunderbird.app.ubuntutouch.FakeCredentialStore
import net.thunderbird.app.ubuntutouch.MailDatabase
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.app.ubuntutouch.UtLegacyAccounts
import net.thunderbird.app.ubuntutouch.UtMailAccount
import net.thunderbird.core.android.account.DeletePolicy
import net.thunderbird.core.android.account.Expunge
import net.thunderbird.core.android.account.MessageFormat
import net.thunderbird.core.android.account.ShowPictures
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UtLegacyAccountRepositoryTest {
    @get:Rule val directory = TemporaryFolder()

    private val secrets = FakeCredentialStore()
    private val account = UtMailAccount(
        AccountIdFactory.create(),
        "Fixture",
        "fixture@example.invalid",
        server("imap", 993),
        server("smtp", 465),
        UUID.randomUUID().toString(),
    )

    private fun <T> session(block: (UtAccountManager, UtAccountLegacySettings, UtLegacyAccountRepository) -> T): T {
        val path = directory.root.toPath().resolve("mail.sqlite")
        return MailDatabase(path).use { database ->
            val accounts = UtAccountManager(AccountSettingsStorage(database), secrets)
            if (accounts.findById(account.id) == null) {
                accounts.createWithPasswords(account, AccountPasswords("in-fixture", "out-fixture"))
            }
            val settings = UtAccountLegacySettings(database, UtAccountSyncSettings(database))
            block(accounts, settings, UtLegacyAccountRepository(accounts, settings))
        }
    }

    @Test
    fun `an account nobody configured keeps the sync defaults of the engine`() = session { _, _, repository ->
        val legacy = runBlocking { repository.observeById(account.id).first() }
        assertThat(legacy).isNotNull()
        assertThat(legacy!!.expungePolicy).isEqualTo(Expunge.EXPUNGE_MANUALLY)
        assertThat(legacy.isSyncRemoteDeletions).isEqualTo(true)
        assertThat(legacy.showPictures).isEqualTo(ShowPictures.NEVER)
    }

    @Test
    fun `an account without a stored interval checks on the default interval`() = session { accounts, settings, _ ->
        val engine = UtLegacyAccounts(accounts, settings).findById(account.id)!!

        assertThat(engine.automaticCheckIntervalMinutes).isEqualTo(15)
    }

    @Test
    fun `reading fetching sending and search settings survive a restart`() {
        session { _, _, repository ->
            runBlocking {
                repository.update(account.id) {
                    it.copy(
                        showPictures = ShowPictures.ALWAYS,
                        isMarkMessageAsReadOnView = true,
                        deletePolicy = DeletePolicy.ON_DELETE,
                        expungePolicy = Expunge.EXPUNGE_IMMEDIATELY,
                        displayCount = 50,
                        messageFormat = MessageFormat.TEXT,
                        quotePrefix = "> ",
                        remoteSearchNumResults = 25,
                    )
                }
            }
        }
        session { _, _, repository ->
            val legacy = runBlocking { repository.observeById(account.id).first() }!!
            assertThat(legacy.showPictures).isEqualTo(ShowPictures.ALWAYS)
            assertThat(legacy.isMarkMessageAsReadOnView).isEqualTo(true)
            assertThat(legacy.deletePolicy).isEqualTo(DeletePolicy.ON_DELETE)
            assertThat(legacy.expungePolicy).isEqualTo(Expunge.EXPUNGE_IMMEDIATELY)
            assertThat(legacy.displayCount).isEqualTo(50)
            assertThat(legacy.messageFormat).isEqualTo(MessageFormat.TEXT)
            assertThat(legacy.quotePrefix).isEqualTo("> ")
            assertThat(legacy.remoteSearchNumResults).isEqualTo(25)
        }
    }

    @Test
    fun `the shared sync engine sees what the settings screens saved`() {
        session { accounts, settings, repository ->
            runBlocking { repository.update(account.id) { it.copy(expungePolicy = Expunge.EXPUNGE_ON_POLL) } }
            val engine = UtLegacyAccounts(accounts, settings).findById(account.id)!!
            assertThat(engine.expungePolicy).isEqualTo(Expunge.EXPUNGE_ON_POLL)
        }
    }

    @Test
    fun `the folder delimiter the engine learns from the server survives a restart`() {
        session { accounts, settings, _ ->
            assertThat(settings.folderPathDelimiter(account.id)).isNull()
            UtLegacyAccounts(accounts, settings).updateSync(account.id) { it.copy(folderPathDelimiter = ".") }
        }
        session { accounts, settings, _ ->
            assertThat(settings.folderPathDelimiter(account.id)).isEqualTo(".")
            assertThat(UtLegacyAccounts(accounts, settings).findById(account.id)!!.folderPathDelimiter).isEqualTo(".")
        }
    }

    @Test
    fun `an interval stored by earlier versions shows in fetching settings and changes go back to the same place`() {
        val path = directory.root.toPath().resolve("mail.sqlite")
        MailDatabase(path).use { UtAccountSyncSettings(it).setIntervalMinutes(account.id, 30) }
        session { _, settings, repository ->
            assertThat(runBlocking { repository.observeById(account.id).first() }!!.automaticCheckIntervalMinutes)
                .isEqualTo(30)
            runBlocking { repository.update(account.id) { it.copy(automaticCheckIntervalMinutes = 60) } }
            assertThat(settings.changes.value).isEqualTo(1)
        }
        MailDatabase(path).use { database ->
            assertThat(UtAccountSyncSettings(database).intervalMinutes(account.id)).isEqualTo(60)
        }
    }

    private fun server(kind: String, port: Int) = ServerSettings(
        kind,
        "localhost",
        port,
        ConnectionSecurity.SSL_TLS_REQUIRED,
        AuthType.PLAIN,
        "fixture",
        null,
        null,
    )
}
