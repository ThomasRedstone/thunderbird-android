package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.AuthenticationFailedException
import com.fsck.k9.mail.CertificateValidationException
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.ssl.PlainSocketFactory
import com.fsck.k9.mail.ssl.TrustedSocketFactory
import com.icegreen.greenmail.util.GreenMail
import com.icegreen.greenmail.util.ServerSetup
import java.io.IOException
import java.net.Socket
import java.nio.file.Files
import java.util.Properties
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.thunderbird.app.ubuntutouch.ui.LiveMailEvent
import net.thunderbird.app.ubuntutouch.ui.LiveMailViewModel
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.core.featureflag.FeatureFlagProvider
import net.thunderbird.core.featureflag.FeatureFlagResult
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import jakarta.mail.Session as JakartaSession
import jakarta.mail.internet.MimeMessage as JakartaMessage

/**
 * A folder sync that fails reaches the caller as the engine's own exception, not as a bare IllegalStateException
 * built from its message: the password prompt, the certificate notification and the diagnostics log all depend on
 * the type. Each case runs Thunderbird's controller against a real IMAP server after one good sync, so the folder
 * list is fresh and only the folder sync itself fails.
 */
class SyncFailureTypeTest {
    @get:Rule val directory = TemporaryFolder()
    private lateinit var server: GreenMail
    private lateinit var database: MailDatabase
    private lateinit var accounts: UtAccountManager
    private lateinit var account: UtMailAccount
    private lateinit var stores: UtMessageStoreProvider
    private lateinit var shared: UtSharedSync
    private lateinit var repository: PersistentLiveMailRepository
    private lateinit var diagnosticLog: java.nio.file.Path
    private var previousMimeDirectory: java.io.File? = null
    private val sockets = SwitchableSockets(ControlledTlsFixture.trusted())
    private val raised = mutableListOf<String>()

    private val errors = object : AccountErrorNotifier by AccountErrorNotifier.None {
        override fun authenticationError(account: AccountId, incoming: Boolean) {
            raised += "authentication"
        }

        override fun certificateError(account: AccountId, incoming: Boolean) {
            raised += "certificate"
        }
    }

    @Before
    fun setUp() {
        server = GreenMail(arrayOf(ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_IMAPS)))
        server.start()
        server.setUser(EMAIL, "fixture", PASSWORD)
        previousMimeDirectory = BinaryTempFileBody.getTempDirectory()
        BinaryTempFileBody.setTempDirectory(directory.newFolder("mime"))
        database = MailDatabase(directory.root.toPath().resolve("mail.sqlite"))
        accounts = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
        val imap = ServerSettings(
            "imap",
            "localhost",
            server.imaps.port,
            ConnectionSecurity.SSL_TLS_REQUIRED,
            AuthType.PLAIN,
            "fixture",
            null,
            null,
        )
        account = UtMailAccount(
            AccountIdFactory.create(),
            "Controlled mailbox",
            EMAIL,
            imap,
            imap.copy(type = "smtp"),
            UUID.randomUUID().toString(),
        )
        accounts.createWithPasswords(account, AccountPasswords(PASSWORD, PASSWORD))
        stores = UtMessageStoreProvider(directory.root.toPath(), TestLogger())
        diagnosticLog = directory.root.toPath().resolve("sync.log")
        shared = buildUtSharedSync(
            ut = accounts,
            stores = stores,
            database = database,
            sockets = sockets,
            oauth = null,
            logger = TestLogger(),
            featureFlags = FeatureFlagProvider { FeatureFlagResult.Disabled },
            newMail = NewMailNotifier { _, _, _ -> },
            errors = errors,
            diagnostics = SyncDiagnosticLog(diagnosticLog),
        )
        repository = PersistentLiveMailRepository(database, stores, shared = shared, accounts = accounts)
        deliver("Held", "Body")
        // One good sync: the folder list is now fresh, so later failures come from the folder sync itself.
        repository.refresh(account.id, "INBOX")
        raised.clear()
    }

    @After
    fun tearDown() {
        shared.close()
        stores.close()
        database.close()
        server.stop()
        BinaryTempFileBody.setTempDirectory(previousMimeDirectory)
    }

    @Test
    fun `a password the server now rejects offers the password update and is logged as such`() = runTest {
        server.userManager.getUser("fixture").password = "revoked-elsewhere"

        val failure = syncFailure()
        assertThat(chain(failure)).contains(AuthenticationFailedException::class.java)

        val shown = refreshOnScreen(backgroundScope)
        assertThat(shown.passwordRejected).isEqualTo(account.id)
        assertThat(shown.notice).isEqualTo(PASSWORD_NOTICE)
        // Thunderbird's own notification for the account is still raised, once per attempt.
        assertThat(raised.distinct()).isEqualTo(listOf("authentication"))
        assertLogged("AuthenticationFailedException")
    }

    @Test
    fun `an untrusted certificate is its own failure type with no password prompt`() = runTest {
        sockets.delegate = JvmTrustedSocketFactory(
            systemTrustManager(StartTlsMaterial(directory.newFolder("other-tls").toPath()).trust),
        )

        val failure = syncFailure()
        assertThat(chain(failure)).contains(CertificateValidationException::class.java)

        val shown = refreshOnScreen(backgroundScope)
        assertThat(shown.passwordRejected).isNull()
        assertThat(shown.notice).isEqualTo(GENERIC_NOTICE)
        // Thunderbird's certificate notification is what tells the user to check the server certificate.
        assertThat(raised.distinct()).isEqualTo(listOf("certificate"))
        assertLogged("CertificateValidationException")
    }

    @Test
    fun `a lost connection is an IOException failure with no password prompt`() = runTest {
        server.stop()

        val failure = syncFailure()
        assertThat(chain(failure)).contains(IOException::class.java)

        val shown = refreshOnScreen(backgroundScope)
        assertThat(shown.passwordRejected).isNull()
        assertThat(shown.notice).isEqualTo(GENERIC_NOTICE)
        assertThat(raised).isEmpty()
        assertLogged("ConnectException")
    }

    @Test
    fun `a server that answers NO is a mail failure with no password prompt`() = runTest {
        armVanishingFolder()

        val failure = syncFailure("Vanishing")
        assertThat(chain(failure).map { it.simpleName }).contains("NegativeImapResponseException")
        assertThat(chain(failure).none { it == AuthenticationFailedException::class.java }).isEqualTo(true)

        armVanishingFolder()
        val shown = refreshOnScreen(backgroundScope, "Vanishing")
        assertThat(shown.passwordRejected).isNull()
        assertThat(shown.notice).isEqualTo(GENERIC_NOTICE)
        assertThat(raised).isEmpty()
        assertLogged("NegativeImapResponseException")
    }

    /**
     * Caches a folder the server then deletes just as the engine asks to open it: the folder list was read, and the
     * server answers NO to the EXAMINE (a refresh of the list alone would have dropped the folder).
     */
    private fun armVanishingFolder() {
        val user = server.userManager.getUser("fixture")
        server.managers.imapHostManager.createMailbox(user, "Vanishing")
        server.managers.imapHostManager.subscribe(user, "Vanishing")
        repository.refresh(account.id, "INBOX")
        // The folder goes the moment the engine asks for it, so the folder list it already read still names it.
        sockets.beforeCommand = { command ->
            if ("Vanishing" in command && Regex("^\\S+ (SELECT|EXAMINE) ").containsMatchIn(command)) {
                server.managers.imapHostManager.deleteMailbox(user, "Vanishing")
            }
        }
    }

    /** What an operation that only syncs [folder] throws. */
    private fun syncFailure(folder: String = "INBOX"): Throwable {
        val result = runCatching { shared.begin(account.id).use { it.sync(folder) } }
        return checkNotNull(result.exceptionOrNull()) { "The sync was expected to fail" }
    }

    /** The mailbox as the user sees it after pulling to refresh [folder], which syncs that folder only. */
    private suspend fun refreshOnScreen(scope: kotlinx.coroutines.CoroutineScope, folder: String = "INBOX") =
        LiveMailViewModel(accounts, SyncOnly(repository, shared), scope).run {
            val opened = repository.folders(account.id).first { it.id == folder }
            event(LiveMailEvent.OpenAccount(account.id, folder = opened))
            state.first { !it.busy && it.folder == opened }
            event(LiveMailEvent.Refresh)
            state.first { !it.busy && it.notice != null }
        }

    private fun assertLogged(errorClass: String) {
        val failed = Files.readAllLines(diagnosticLog).filter { "fail step=sync" in it }
        assertThat(failed.isEmpty()).isEqualTo(false)
        failed.forEach { line ->
            assertThat(line.substringAfter("error=")).contains(errorClass)
            assertThat(line).doesNotContain("IllegalStateException")
            // Class names only: never messages, which can quote server names, addresses or mail.
            assertThat(line).doesNotContain(PASSWORD)
            assertThat(line).doesNotContain(EMAIL)
            assertThat(line).doesNotContain("127.0.0.1")
        }
    }

    private fun chain(failure: Throwable): List<Class<*>> =
        generateSequence(failure) { it.cause?.takeIf { cause -> cause !== it } }
            .flatMap { listOf(it.javaClass) + it.javaClass.superclasses() }
            .toList()

    private fun Class<*>.superclasses(): List<Class<*>> =
        generateSequence(superclass) { it.superclass }.toList()

    private fun deliver(subject: String, body: String) {
        val message = JakartaMessage(
            JakartaSession.getInstance(Properties()),
            (
                "From: $EMAIL\r\nTo: $EMAIL\r\nSubject: $subject\r\n" +
                    "Message-ID: <${UUID.randomUUID()}@example.invalid>\r\n" +
                    "Content-Type: text/plain; charset=utf-8\r\n\r\n$body\r\n"
                ).byteInputStream(),
        )
        server.userManager.getUser("fixture").deliver(message)
    }

    /** The repository, except that a refresh syncs only the folder, as an operation after a queued change does. */
    private class SyncOnly(
        real: PersistentLiveMailRepository,
        private val shared: UtSharedSync,
    ) : LiveMailRepository by real {
        override fun refresh(account: AccountId, folder: String?, operation: MailOperation) {
            shared.begin(account, operation).use { it.sync(checkNotNull(folder)) }
        }
    }

    /** A connected socket whose outgoing commands are shown to [onCommand] before they reach the server. */
    private class Watched(private val inner: Socket, private val onCommand: (String) -> Unit) : Socket() {
        override fun connect(endpoint: java.net.SocketAddress) = inner.connect(endpoint)
        override fun connect(endpoint: java.net.SocketAddress, timeout: Int) = inner.connect(endpoint, timeout)
        override fun isConnected() = inner.isConnected
        override fun isClosed() = inner.isClosed
        override fun setSoTimeout(timeout: Int) {
            inner.soTimeout = timeout
        }
        override fun getSoTimeout() = inner.soTimeout
        override fun getInputStream() = inner.getInputStream()
        override fun close() = inner.close()
        override fun getOutputStream(): java.io.OutputStream = object : java.io.FilterOutputStream(
            inner.getOutputStream(),
        ) {
            override fun write(bytes: ByteArray, offset: Int, length: Int) {
                onCommand(String(bytes, offset, length, Charsets.US_ASCII))
                out.write(bytes, offset, length)
            }
        }
    }

    private class SwitchableSockets(@Volatile var delegate: TrustedSocketFactory) :
        TrustedSocketFactory, PlainSocketFactory {
        @Volatile var beforeCommand: (String) -> Unit = {}

        override fun createPlainSocket(): Socket = (delegate as PlainSocketFactory).createPlainSocket()

        override fun createSocket(socket: Socket?, host: String, port: Int, clientCertificateAlias: String?): Socket =
            delegate.createSocket(socket, host, port, clientCertificateAlias).let { Watched(it) { beforeCommand(it) } }
    }

    private companion object {
        const val EMAIL = "fixture@example.invalid"
        const val PASSWORD = "fixture-password"
        const val PASSWORD_NOTICE =
            "The server rejected the saved password. Update the password in the incoming server settings."
        const val GENERIC_NOTICE =
            "Unable to complete the operation. Cached mail is retained. Check connection and account settings."
    }
}
