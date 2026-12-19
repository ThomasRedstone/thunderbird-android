package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import com.fsck.k9.backend.api.FolderInfo
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mail.internet.BinaryTempFileBody
import java.util.UUID
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SentCopyStoreTest {
    @get:Rule val directory = TemporaryFolder()
    private var previous: java.io.File? = null

    @Before
    fun prepare() {
        previous = BinaryTempFileBody.getTempDirectory()
        BinaryTempFileBody.setTempDirectory(directory.newFolder("mime"))
    }

    private val registry = StoreFixtureRegistry { directory.root }

    @After
    fun cleanup() {
        registry.close()
        BinaryTempFileBody.setTempDirectory(previous)
    }

    private fun seeds(database: MailDatabase): StoreTestFixtures = registry.of(database)

    @Test
    fun `local only preference is account scoped`() {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val account = account(database)
            val other = account(database)
            val copies = SentCopyStore(database, seeds(database).stores)
            assertThat(copies.target(account.id)).isEqualTo("Sent")
            copies.configure(account.id, null)
            assertThat(copies.target(account.id)).isEqualTo(null)
            assertThat(copies.target(other.id)).isEqualTo("Sent")
            assertThat(runCatching { copies.configure(account.id, "missing") }.isFailure).isTrue()
        }
    }

    private fun account(database: MailDatabase): UtMailAccount {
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
        val account = UtMailAccount(
            AccountIdFactory.create(),
            "Fixture",
            "fixture@example.invalid",
            settings,
            settings.copy(type = "smtp", port = 465),
            UUID.randomUUID().toString(),
        )
        AccountSettingsStorage(database).insert(account)
        seeds(database).createFolders(account.id, FolderInfo("Sent", "Sent", FolderType.SENT))
        return account
    }
}
