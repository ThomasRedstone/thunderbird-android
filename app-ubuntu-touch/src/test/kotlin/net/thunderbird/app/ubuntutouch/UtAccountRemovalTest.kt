package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.icegreen.greenmail.util.GreenMail
import com.icegreen.greenmail.util.ServerSetup
import jakarta.mail.internet.MimeMessage
import java.nio.file.Files
import java.util.Properties
import java.util.UUID
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.After
import org.junit.AfterClass
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import jakarta.mail.Session as JakartaSession

/**
 * Removing an account from Thunderbird's account settings ends in [UtAccountManager.delete]. With two GreenMail
 * accounts that have cached mail, only the removed account's credentials, settings and cached mail may go.
 */
class UtAccountRemovalTest {
    @get:Rule val directory = TemporaryFolder()
    private lateinit var database: MailDatabase
    private lateinit var credentials: FakeCredentialStore
    private lateinit var stores: UtMessageStoreProvider
    private lateinit var accounts: UtAccountManager
    private lateinit var first: UtMailAccount
    private lateinit var second: UtMailAccount
    private var previousMime: java.io.File? = null

    @Before
    fun setUp() {
        server.purgeEmailFromAllMailboxes()
        previousMime = BinaryTempFileBody.getTempDirectory()
        BinaryTempFileBody.setTempDirectory(directory.newFolder("mime"))
        database = MailDatabase(directory.root.toPath().resolve("mail.sqlite"))
        credentials = FakeCredentialStore()
        stores = UtMessageStoreProvider(directory.root.toPath(), TestLogger())
        accounts = UtAccountManager(AccountSettingsStorage(database), credentials, onDeleted = { stores.delete(it) })
        first = account("first@example.invalid", "first")
        second = account("second@example.invalid", "second")
        accounts.createWithPasswords(first, AccountPasswords("first-fixture-pw", "first-fixture-pw"))
        accounts.createWithPasswords(second, AccountPasswords("second-fixture-pw", "second-fixture-pw"))
        deliver("first", "First cached")
        deliver("second", "Second cached")
        sync(first)
        sync(second)
    }

    @After
    fun tearDown() {
        stores.close()
        database.close()
        BinaryTempFileBody.setTempDirectory(previousMime)
    }

    @Test
    fun `removing one account deletes its credentials and cached mail and leaves the other untouched`() {
        assertThat(cachedSubjects(first)).isEqualTo(setOf("First cached"))
        assertThat(cachedSubjects(second)).isEqualTo(setOf("Second cached"))
        assertThat(Files.exists(storeFile(first))).isTrue()
        val firstKey = first.credentialKey
        val secondKey = second.credentialKey
        val secondIncoming = accounts.passwords(second.id).incoming

        accounts.delete(first.id)

        assertThat(accounts.findById(first.id)).isNull()
        assertThat(credentials.values.containsKey(firstKey)).isFalse()
        assertThat(Files.exists(storeFile(first))).isFalse()
        assertThat(Files.exists(storeFile(second))).isTrue()
        assertThat(accounts.findById(second.id)).isEqualTo(second)
        assertThat(credentials.values.keys).isEqualTo(setOf(secondKey))
        assertThat(accounts.passwords(second.id).incoming).isEqualTo(secondIncoming)
        assertThat(cachedSubjects(second)).isEqualTo(setOf("Second cached"))
        assertThat(accounts.hasPendingCredentialCleanup()).isFalse()
    }

    @Test
    fun `a locked keyring refuses removal and keeps the account and its cached mail`() {
        credentials.locked = true
        val refused = runCatching { accounts.delete(first.id) }
        credentials.locked = false

        assertThat(refused.isFailure).isTrue()
        assertThat(accounts.findById(first.id)).isNotNull()
        assertThat(cachedSubjects(first)).isEqualTo(setOf("First cached"))
        // The journal keeps the credential as pending, so retrying removal after unlocking finishes the job.
        accounts.delete(first.id)
        assertThat(accounts.findById(first.id)).isNull()
        assertThat(credentials.values.containsKey(first.credentialKey)).isFalse()
        assertThat(cachedSubjects(second)).isEqualTo(setOf("Second cached"))
    }

    private fun storeFile(account: UtMailAccount) =
        directory.root.toPath().resolve("thunderbird-store").resolve("${account.id}.db")

    private fun cachedSubjects(account: UtMailAccount): Set<String> {
        val inbox = stores.backendStorage(account.id).getFolder("INBOX")
        return inbox.getMessageServerIds().map { uid -> subjectOf(account, uid) }.toSet()
    }

    private fun subjectOf(account: UtMailAccount, uid: String): String =
        localRepository(database, accounts, stores).messages(account.id, "INBOX")
            .first { it.id == uid }.subject

    private fun sync(account: UtMailAccount) {
        val engine =
            fixtureEngine(
                accounts,
                stores,
                database,
                JvmTrustedSocketFactory(systemTrustManager(ControlledTlsFixture.trust)),
            )
        engine.begin(account.id).use {
            it.refreshFolders()
            it.sync("INBOX")
        }
        engine.close()
    }

    private fun account(address: String, user: String) = UtMailAccount(
        AccountIdFactory.create(),
        user,
        address,
        settings("imap", server.imaps.port, user),
        settings("smtp", server.smtps.port, user),
        UUID.randomUUID().toString(),
    )

    private fun settings(type: String, port: Int, user: String) = ServerSettings(
        type,
        "localhost",
        port,
        ConnectionSecurity.SSL_TLS_REQUIRED,
        AuthType.PLAIN,
        user,
        null,
        null,
    )

    private fun deliver(user: String, subject: String) {
        val raw = "From: sender@example.invalid\r\nTo: $user@example.invalid\r\nSubject: $subject\r\n" +
            "Message-ID: <${UUID.randomUUID()}@example.invalid>\r\n" +
            "Content-Type: text/plain; charset=utf-8\r\n\r\nBody of $subject\r\n"
        server.userManager.getUser(
            user,
        ).deliver(MimeMessage(JakartaSession.getInstance(Properties()), raw.byteInputStream()))
    }

    companion object {
        private lateinit var server: GreenMail

        @BeforeClass
        @JvmStatic
        fun startServer() {
            ControlledTlsFixture.trust
            server = GreenMail(
                arrayOf(
                    ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_IMAPS),
                    ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_SMTPS),
                ),
            )
            server.start()
            server.setUser("first@example.invalid", "first", "first-fixture-pw")
            server.setUser("second@example.invalid", "second", "second-fixture-pw")
        }

        @AfterClass
        @JvmStatic
        fun stopServer() {
            if (::server.isInitialized) server.stop()
        }
    }
}
