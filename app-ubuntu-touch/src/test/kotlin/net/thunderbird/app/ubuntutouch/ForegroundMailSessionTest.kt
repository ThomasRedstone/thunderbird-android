package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.isTrue
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.AuthenticationFailedException
import com.fsck.k9.mail.CertificateValidationException
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.MissingCapabilityException
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.internet.MimeMessage
import com.fsck.k9.mail.internet.MimeUtility
import com.icegreen.greenmail.util.GreenMail
import com.icegreen.greenmail.util.ServerSetup
import jakarta.mail.internet.InternetAddress
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import java.util.Properties
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import net.thunderbird.app.ubuntutouch.ui.LiveMailEvent
import net.thunderbird.app.ubuntutouch.ui.LiveMailViewModel
import net.thunderbird.components.core.logging.DefaultLogger
import net.thunderbird.components.core.logging.LogEvent
import net.thunderbird.components.core.logging.LogLevel
import net.thunderbird.components.core.logging.LogSink
import net.thunderbird.core.android.account.Identity
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.After
import org.junit.AfterClass
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import jakarta.mail.Session as JakartaSession
import jakarta.mail.internet.MimeMessage as JakartaMessage

@Suppress("LargeClass") // Real-engine protocol cases share one owned TLS/server/database lifecycle fixture.
class ForegroundMailSessionTest {
    @get:Rule val directory = TemporaryFolder()
    private lateinit var database: MailDatabase
    private lateinit var accounts: UtAccountManager
    private lateinit var account: UtMailAccount
    private var previousMimeDirectory: java.io.File? = null
    private var logEvents = 0
    private val stores by lazy { UtMessageStoreProvider(directory.root.toPath(), logger) }
    private val logger = DefaultLogger(object : LogSink {
        override val level: LogLevel = LogLevel.VERBOSE
        override fun log(event: LogEvent) {
            logEvents++
        }
    })

    @Before
    fun setupAccount() {
        server.purgeEmailFromAllMailboxes()
        previousMimeDirectory = BinaryTempFileBody.getTempDirectory()
        database = MailDatabase(directory.root.toPath().resolve("mail.sqlite"))
        accounts = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
        account = UtMailAccount(
            AccountIdFactory.create(),
            "Controlled mailbox",
            EMAIL,
            settings("imap", server.imaps.port),
            settings("smtp", server.smtps.port),
            UUID.randomUUID().toString(),
        )
        accounts.createWithPasswords(account, AccountPasswords(PASSWORD, PASSWORD))
    }

    @After
    fun closeDatabase() {
        stores.close()
        database.close()
        BinaryTempFileBody.setTempDirectory(previousMimeDirectory)
    }

    @Test
    fun `opening an uncached server result saves only that message without changing server read flags`() {
        deliver("Needle selected", "Controlled selected body")
        deliver("Needle other", "Other body")
        val testSubject = serverSearchOperations()
        val results = testSubject.search(account.id, "INBOX", ServerMailQuery("Needle"), MailOperation())
        val selected = results.messages.single { it.subject == "Needle selected" }
        val content = testSubject.open(results, selected.id, MailOperation())
        assertThat(content.complete).isTrue()
        assertThat(content.body.trim()).isEqualTo("Controlled selected body")
        assertThat(content.summary.unread).isTrue()
        val cache = stores.backendStorage(account.id).getFolder("INBOX")
        assertThat(cache.getMessageServerIds()).isEqualTo(setOf(selected.id))
        assertThat(cache.getFolderExtraNumber("imapUidValidity")).isEqualTo(results.generation)
        assertThat(MessageOriginStore(database).binding(account.id, "INBOX", selected.id)).isEqualTo(results.binding)
        withOracleInbox(expungeOnClose = false) { inbox ->
            assertThat(inbox.messages.all { !it.isSet(jakarta.mail.Flags.Flag.SEEN) }).isTrue()
        }
        Files.list(directory.root.toPath().resolve("mime")).use { assertThat(it.count()).isEqualTo(0L) }
        assertThat(logEvents).isEqualTo(0)
    }

    @Test
    fun `server result rejects stale remote or cached mailbox generation without a cache write`() {
        deliver("Needle", "Body")
        val testSubject = serverSearchOperations()
        val results = testSubject.search(account.id, "INBOX", ServerMailQuery("Needle"), MailOperation())
        val uid = results.messages.single().id
        assertThat(
            runCatching {
                testSubject.open(results.copy(generation = results.generation + 1), uid, MailOperation())
            }.isFailure,
        ).isTrue()
        val cache = stores.backendStorage(account.id).getFolder("INBOX")
        cache.setFolderExtraNumber("imapUidValidity", results.generation + 1)
        cache.setFolderExtraString(CACHE_BINDING_KEY, results.binding)
        assertThat(runCatching { testSubject.open(results, uid, MailOperation()) }.isFailure).isTrue()
        assertThat(cache.getFolderExtraNumber("imapUidValidity")).isEqualTo(results.generation + 1)
        cache.setFolderExtraNumber("imapUidValidity", results.generation)
        cache.setFolderExtraString(CACHE_BINDING_KEY, "different connection")
        assertThat(runCatching { testSubject.open(results, uid, MailOperation()) }.isFailure).isTrue()
        assertThat(cache.getFolderExtraString(CACHE_BINDING_KEY)).isEqualTo("different connection")
        assertThat(cache.getMessageServerIds()).isEqualTo(emptySet())
        Files.list(directory.root.toPath().resolve("mime")).use { assertThat(it.count()).isEqualTo(0L) }
    }

    @Test
    fun `server result from a replaced account connection cannot be opened`() {
        deliver("Needle", "Body")
        val testSubject = serverSearchOperations()
        val results = testSubject.search(account.id, "INBOX", ServerMailQuery("Needle"), MailOperation())
        accounts.replacePasswords(account.id, AccountPasswords(PASSWORD, PASSWORD))
        assertThat(
            runCatching {
                testSubject.open(results, results.messages.single().id, MailOperation())
            }.isFailure,
        ).isTrue()
        assertThat(stores.backendStorage(account.id).getFolder("INBOX").getMessageServerIds())
            .isEqualTo(emptySet())
    }

    @Test
    fun `failed server result save rolls back generation initialization with message bytes`() {
        deliver("Needle", "Body")
        val testSubject = serverSearchOperations()
        val results = testSubject.search(account.id, "INBOX", ServerMailQuery("Needle"), MailOperation())
        database.execute(
            "CREATE TRIGGER fail_search_cache BEFORE INSERT ON message_origins " +
                "BEGIN SELECT RAISE(ABORT,'fixture'); END",
        )
        assertThat(
            runCatching {
                testSubject.open(results, results.messages.single().id, MailOperation())
            }.isFailure,
        ).isTrue()
        val cache = stores.backendStorage(account.id).getFolder("INBOX")
        assertThat(cache.getFolderExtraNumber("imapUidValidity")).isEqualTo(null)
        assertThat(cache.getFolderExtraString(CACHE_BINDING_KEY)).isEqualTo(null)
        assertThat(cache.getMessageServerIds()).isEqualTo(emptySet())
        Files.list(directory.root.toPath().resolve("mime")).use { assertThat(it.count()).isEqualTo(0L) }
    }

    @Test
    fun `vanished server result cannot create an empty cached message`() {
        deliver("Needle", "Body")
        val testSubject = serverSearchOperations()
        val results = testSubject.search(account.id, "INBOX", ServerMailQuery("Needle"), MailOperation())
        withOracleInbox { it.messages.single().setFlag(jakarta.mail.Flags.Flag.DELETED, true) }
        assertThat(
            runCatching {
                testSubject.open(results, results.messages.single().id, MailOperation())
            }.isFailure,
        ).isTrue()
        assertThat(stores.backendStorage(account.id).getFolder("INBOX").getMessageServerIds())
            .isEqualTo(emptySet())
    }

    @Test
    fun `cancelled or unlisted server result cannot write cache bytes`() {
        deliver("Needle", "Body")
        val testSubject = serverSearchOperations()
        val results = testSubject.search(account.id, "INBOX", ServerMailQuery("Needle"), MailOperation())
        val operation = MailOperation().apply { close() }
        assertThat(
            runCatching {
                testSubject.open(results, results.messages.single().id, operation)
            }.isFailure,
        ).isTrue()
        assertThat(runCatching { testSubject.open(results, "4294967295", MailOperation()) }.isFailure).isTrue()
        assertThat(stores.backendStorage(account.id).getFolder("INBOX").getMessageServerIds())
            .isEqualTo(emptySet())
    }

    private fun serverSearchOperations(): PersistentServerSearchOperations {
        val sessions = factory()
        sessions.open(account.id).use { it.refreshFolders() }
        return PersistentServerSearchOperations(database, accounts, sessions, stores)
    }

    @Test
    fun `server search finds uncached body text without changing cache or read flags`() {
        deliver("Header match", "Other body")
        deliver("Body match", "Needle remote body")
        val operation = MailOperation()
        factory().open(account.id, operation).use { testSubject ->
            val headers = testSubject.searchServer("INBOX", ServerMailQuery("Needle"))
            assertThat(headers.messages).isEqualTo(emptyList())
            val body = testSubject.searchServer("INBOX", ServerMailQuery("Needle", fullText = true))
            assertThat(body.messages.single().subject).isEqualTo("Body match")
            assertThat(body.messages.single().unread).isTrue()
            assertThat(body.account).isEqualTo(account.id)
            assertThat(body.folder).isEqualTo("INBOX")
            assertThat(body.generation > 0).isTrue()
            assertThat(body.binding).isEqualTo(mailCacheBinding(account))
            assertThat(body.toString()).isEqualTo("ServerMailResults(redacted)")
            assertThat(stores.backendStorage(account.id).getFolderServerIds()).isEqualTo(emptyList())
            operation.close()
            assertThat(runCatching { testSubject.searchServer("INBOX", ServerMailQuery("Needle")) }.isFailure).isTrue()
        }
        withOracleInbox(expungeOnClose = false) { inbox ->
            assertThat(inbox.messages.all { !it.isSet(jakarta.mail.Flags.Flag.SEEN) }).isTrue()
        }
        Files.list(directory.root.toPath().resolve("mime")).use { assertThat(it.count()).isEqualTo(0L) }
        assertThat(logEvents).isEqualTo(0)
    }

    @Test
    fun `server search limits newest matching headers and excludes deleted messages`() {
        deliver("Needle older", "Fixture")
        deliver("Needle newer", "Fixture")
        deliver("Needle deleted", "Fixture")
        withOracleInbox(expungeOnClose = false) { inbox ->
            inbox.messages.single { it.subject == "Needle deleted" }.setFlag(jakarta.mail.Flags.Flag.DELETED, true)
        }
        factory().open(account.id).use { testSubject ->
            val result = testSubject.searchServer("INBOX", ServerMailQuery("Needle", limit = 1))
            assertThat(result.messages.single().subject).isEqualTo("Needle newer")
            assertThat(result.matched).isEqualTo(2)
            assertThat(result.limited).isTrue()
        }
        withOracleInbox(expungeOnClose = false) { inbox -> assertThat(inbox.messageCount).isEqualTo(3) }
        assertThat(logEvents).isEqualTo(0)
    }

    @Test
    fun `copy preserves source and unrelated deleted messages and requires review before another copy`() {
        deliver("Unrelated", "Keep this deleted message")
        val key = prepareMoveSource()
        withOracleInbox(expungeOnClose = false) { inbox ->
            inbox.messages.single { it.subject == "Unrelated" }.setFlag(jakarta.mail.Flags.Flag.DELETED, true)
            inbox.messages.single { it.subject == "Move fixture" }.setFlag(jakarta.mail.Flags.Flag.FLAGGED, true)
        }
        val testSubject = PersistentMailMoveOperations(database, accounts, factory(), stores)
        val queued = testSubject.enqueue(key, "Move fixture target", kind = MailMoveKind.COPY)
        val complete = testSubject.submit(queued, MailOperation(), false)
        assertThat(complete.state).isEqualTo(MailMoveState.COMPLETE)
        withOracleInbox(expungeOnClose = false) { inbox ->
            assertThat(inbox.messageCount).isEqualTo(2)
            assertThat(
                (inbox as jakarta.mail.UIDFolder).getUID(
                    inbox.messages.single { it.subject == "Move fixture" },
                ).toString(),
            ).isEqualTo(key.uid)
            assertThat(
                inbox.messages.single {
                    it.subject == "Unrelated"
                }.isSet(jakarta.mail.Flags.Flag.DELETED),
            ).isTrue()
            assertThat(
                inbox.messages.single {
                    it.subject == "Move fixture"
                }.isSet(jakarta.mail.Flags.Flag.FLAGGED),
            ).isTrue()
        }
        withOracleMoveTarget {
            assertThat(it.messageCount).isEqualTo(1)
            assertThat(it.messages.single().isSet(jakarta.mail.Flags.Flag.FLAGGED)).isTrue()
        }
        assertThat(testSubject.reconcile(complete, MailOperation())).isTrue()
        assertThat(MailMovePayloadStore(database, stores).info(account.id, complete.id)).isEqualTo(null)
        assertThat(
            runCatching {
                testSubject.enqueue(key, "Move fixture target", kind = MailMoveKind.COPY)
            }.isFailure,
        ).isTrue()
        val repeated = testSubject.enqueue(
            key,
            "Move fixture target",
            kind = MailMoveKind.COPY,
            acknowledgeDuplicateRisk = true,
        )
        assertThat(testSubject.submit(repeated, MailOperation(), false).state).isEqualTo(MailMoveState.COMPLETE)
        withOracleMoveTarget { assertThat(it.messageCount).isEqualTo(2) }
        withOracleInbox(expungeOnClose = false) { assertThat(it.messageCount).isEqualTo(2) }
        assertThat(logEvents).isEqualTo(0)
    }

    @Test
    fun `lost copy acknowledgement keeps source and unknown journal without repeating the server copy`() {
        val key = prepareMoveSource()
        val material = StartTlsMaterial(directory.root.toPath())
        StartTlsGateway(true, server.imap.port, material.context, dropMoveAcknowledgement = true).use { gateway ->
            accounts.updateSync(account.id) {
                it.copy(
                    incoming = settings(
                        "imap",
                        gateway.port,
                    ).copy(connectionSecurity = ConnectionSecurity.STARTTLS_REQUIRED),
                )
            }
            val sessions = ForegroundMailSessionFactory(
                accounts,
                database,
                JvmTrustedSocketFactory(systemTrustManager(material.trust)),
                logger,
                directory.root.toPath().resolve("copy-mime"),
                stores = stores,
            )
            sessions.open(account.id).use {
                it.downloadMessage("INBOX", key.uid)
                it.sync("Move fixture target")
            }
            val testSubject = PersistentMailMoveOperations(database, accounts, sessions, stores)
            val queued = testSubject.enqueue(key, "Move fixture target", kind = MailMoveKind.COPY)
            val unknown = testSubject.submit(queued, MailOperation(), false)
            assertThat(unknown.state).isEqualTo(MailMoveState.UNKNOWN)
            assertThat(unknown.kind).isEqualTo(MailMoveKind.COPY)
            assertThat(gateway.droppedMoveAcknowledgements.get()).isEqualTo(1)
            assertThat(gateway.droppedMoveWasAtomic.get()).isFalse()
            assertThat(testSubject.reconcile(unknown, MailOperation())).isTrue()
            assertThat(runCatching { testSubject.submit(unknown, MailOperation(), false) }.isFailure).isTrue()
            assertThat(MailMovePayloadStore(database, stores).info(account.id, unknown.id) != null).isTrue()
            withOracleMoveTarget { assertThat(it.messageCount).isEqualTo(1) }
            withOracleInbox { assertThat(it.messageCount).isEqualTo(1) }
            assertThat(gateway.droppedMoveAcknowledgements.get()).isEqualTo(1)
        }
        assertThat(logEvents).isEqualTo(0)
    }

    @Test
    fun `confirmed move preserves unrelated deleted mail and resyncs both cached folders`() {
        deliver("Unrelated", "Keep this deleted message")
        val key = prepareMoveSource()
        withOracleInbox { marker ->
            marker.messages.single { it.subject == "Unrelated" }.setFlag(jakarta.mail.Flags.Flag.DELETED, true)
            val testSubject = PersistentMailMoveOperations(database, accounts, factory(), stores)
            testSubject.configureRole(key, MailFolderRole.ARCHIVE, "Move fixture target")
            val queued = testSubject.enqueue(key, "Move fixture target", MailFolderRole.ARCHIVE)
            assertThat(testSubject.submit(queued, MailOperation(), false).state).isEqualTo(MailMoveState.COMPLETE)
            withOracleInbox { inbox ->
                assertThat(inbox.messageCount).isEqualTo(1)
                assertThat(inbox.messages.single().subject).isEqualTo("Unrelated")
            }
            withOracleMoveTarget { target ->
                assertThat(target.messageCount).isEqualTo(1)
                assertThat(target.messages.single().subject).isEqualTo("Move fixture")
            }
        }
        factory().open(account.id).use {
            it.sync("INBOX")
            it.sync("Move fixture target")
        }
        val storage = stores.backendStorage(account.id)
        assertThat(storage.getFolder("INBOX").isMessagePresent(key.uid)).isFalse()
        assertThat(storage.getFolder("Move fixture target").getMessageServerIds().size).isEqualTo(1)
        assertThat(logEvents).isEqualTo(0)
    }

    @Test
    fun `lost move copy acknowledgement retains unknown outcome without a second server copy`() {
        val key = prepareMoveSource()
        val material = StartTlsMaterial(directory.root.toPath())
        StartTlsGateway(true, server.imap.port, material.context, dropMoveAcknowledgement = true).use { gateway ->
            accounts.updateSync(account.id) {
                it.copy(
                    incoming = settings(
                        "imap",
                        gateway.port,
                    ).copy(connectionSecurity = ConnectionSecurity.STARTTLS_REQUIRED),
                )
            }
            val sessions = ForegroundMailSessionFactory(
                accounts,
                database,
                JvmTrustedSocketFactory(systemTrustManager(material.trust)),
                logger,
                directory.root.toPath().resolve("move-mime"),
                stores = stores,
            )
            sessions.open(account.id).use {
                it.downloadMessage("INBOX", key.uid)
                it.sync("Move fixture target")
            }
            val store = MailMoveStore(database, stores)
            val queued = store.enqueue(key, "Move fixture target")
            val testSubject = MailMoveRunner(store, SessionMailMoveTransport(sessions))
            val outcome = testSubject.run(queued, MailOperation())
            assertThat(outcome.state).isEqualTo(MailMoveState.UNKNOWN)
            assertThat(gateway.droppedMoveAcknowledgements.get()).isEqualTo(1)
            assertThat(runCatching { testSubject.run(outcome, MailOperation()) }.isFailure).isTrue()
            withOracleMoveTarget { assertThat(it.messageCount).isEqualTo(1) }
            assertThat(
                stores.backendStorage(account.id).getFolder("INBOX").isMessagePresent(key.uid),
            ).isTrue()
            val operations = PersistentMailMoveOperations(database, accounts, sessions, stores)
            assertThat(operations.overview(null).history.single().move.state).isEqualTo(MailMoveState.UNKNOWN)
            operations.retained(outcome, 0)
            assertThat(operations.reconcile(outcome, MailOperation())).isTrue()
            assertThat(store.list(account.id).single().state).isEqualTo(MailMoveState.UNKNOWN)
            assertThat(gateway.droppedMoveAcknowledgements.get()).isEqualTo(1)
            withOracleMoveTarget { assertThat(it.messageCount).isEqualTo(1) }
        }
        assertThat(logEvents).isEqualTo(0)
    }

    @Test
    fun `cancellation releases stalled move handoff without waiting for account deregistration`() {
        val key = prepareMoveSource()
        val material = StartTlsMaterial(directory.root.toPath())
        StartTlsGateway(true, server.imap.port, material.context, stallMoveAcknowledgement = true).use { gateway ->
            accounts.updateSync(account.id) {
                it.copy(
                    incoming = settings(
                        "imap",
                        gateway.port,
                    ).copy(connectionSecurity = ConnectionSecurity.STARTTLS_REQUIRED),
                )
            }
            val sessions = ForegroundMailSessionFactory(
                accounts,
                database,
                JvmTrustedSocketFactory(systemTrustManager(material.trust)),
                logger,
                directory.root.toPath().resolve("move-cancel-mime"),
                stores = stores,
            )
            sessions.open(account.id).use {
                it.downloadMessage("INBOX", key.uid)
                it.sync("Move fixture target")
            }
            val store = MailMoveStore(database, stores)
            val queued = store.enqueue(key, "Move fixture target")
            val operation = MailOperation()
            val workers = Executors.newFixedThreadPool(2)
            try {
                val testSubject = MailMoveRunner(store, SessionMailMoveTransport(sessions))
                val pending = workers.submit<MailMove> { testSubject.run(queued, operation) }
                check(gateway.moveTransferStarted.await(5, TimeUnit.SECONDS))
                val closing = workers.submit { operation.close() }
                closing.get(2, TimeUnit.SECONDS)
                assertThat(pending.get(2, TimeUnit.SECONDS).state).isEqualTo(MailMoveState.UNKNOWN)
                withOracleMoveTarget { assertThat(it.messageCount).isEqualTo(1) }
            } finally {
                gateway.close()
                workers.shutdownNow()
                check(workers.awaitTermination(5, TimeUnit.SECONDS))
            }
        }
        assertThat(logEvents).isEqualTo(0)
    }

    @Test
    fun `failed source verification retains old cache and cannot authorize a move for the new connection`() {
        val key = prepareMoveSource()
        val folder = stores.backendStorage(account.id).getFolder("INBOX")
        val original = checkNotNull(StoreMailReads(stores).raw(account.id, "INBOX", key.uid))
        val origin = MessageOriginStore(database).binding(account.id, "INBOX", key.uid)
        val material = StartTlsMaterial(directory.root.toPath())
        StartTlsGateway(true, server.imap.port, material.context, dropFetchBody = true).use { gateway ->
            accounts.updateSync(account.id) {
                it.copy(
                    incoming = settings(
                        "imap",
                        gateway.port,
                    ).copy(connectionSecurity = ConnectionSecurity.STARTTLS_REQUIRED),
                )
            }
            val sessions = ForegroundMailSessionFactory(
                accounts,
                database,
                JvmTrustedSocketFactory(systemTrustManager(material.trust)),
                logger,
                directory.root.toPath().resolve("verify-mime"),
                stores = stores,
            )
            assertThat(
                runCatching {
                    sessions.open(account.id).use { it.downloadMessage("INBOX", key.uid) }
                }.isFailure,
            ).isTrue()
            sessions.open(account.id).use { it.sync("Move fixture target") }
            val retained = checkNotNull(StoreMailReads(stores).raw(account.id, "INBOX", key.uid))
            assertThat(retained.contentEquals(original)).isTrue()
            assertThat(MessageOriginStore(database).binding(account.id, "INBOX", key.uid)).isEqualTo(origin)
            assertThat(
                runCatching {
                    MailMoveStore(database, stores).enqueue(key, "Move fixture target")
                }.isFailure,
            ).isTrue()
            withOracleInbox { assertThat(it.messageCount).isEqualTo(1) }
            withOracleMoveTarget { assertThat(it.messageCount).isEqualTo(0) }
        }
        assertThat(logEvents).isEqualTo(0)
    }

    @Test
    fun `retained source survives failed destination sync and releases only after verified cached recovery`() {
        val key = prepareMoveSource()
        val source = stores.backendStorage(account.id).getFolder("INBOX")
        val raw = checkNotNull(StoreMailReads(stores).raw(account.id, "INBOX", key.uid))
        val store = MailMoveStore(database, stores)
        val queued = store.enqueue(key, "Move fixture target")
        val complete = MailMoveRunner(store, SessionMailMoveTransport(factory())).run(queued, MailOperation())
        assertThat(complete.state).isEqualTo(MailMoveState.COMPLETE)
        factory().open(account.id).use { it.sync("INBOX") }
        assertThat(source.isMessagePresent(key.uid)).isFalse()
        assertThat(
            runCatching {
                factory(trusted = false).open(account.id).use { it.sync("Move fixture target") }
            }.isFailure,
        ).isTrue()
        withOracleMoveTarget { assertThat(it.messageCount).isEqualTo(1) }
        database.close()
        database = MailDatabase(directory.root.toPath().resolve("mail.sqlite"))
        val retained = MailMovePayloadStore(database, stores)
        assertThat(retained.page(account.id, complete.id, 0).text).isEqualTo(escapedSourceBytes(raw))
        assertThat(retained.info(account.id, complete.id)?.complete).isEqualTo(true)
        assertThat(runCatching { retained.releaseAfterDestinationCache(complete, "missing") }.isFailure).isTrue()
        factory().open(account.id).use { it.sync("Move fixture target") }
        val target = stores.backendStorage(account.id).getFolder("Move fixture target")
        retained.releaseAfterDestinationCache(complete, target.getMessageServerIds().single())
        assertThat(retained.info(account.id, complete.id)).isEqualTo(null)
        assertThat(target.getMessageServerIds().size).isEqualTo(1)
        assertThat(logEvents).isEqualTo(0)
    }

    @Test
    fun `changed trash destination cannot queue an old shortcut target or silently retarget an existing intent`() {
        val key = prepareMoveSource()
        val testSubject = PersistentMailMoveOperations(database, accounts, factory(), stores)
        testSubject.configureRole(key, MailFolderRole.TRASH, "Move fixture target")
        testSubject.configureRole(key, MailFolderRole.TRASH, "INBOX")
        assertThat(
            runCatching {
                testSubject.enqueue(key, "Move fixture target", MailFolderRole.TRASH)
            }.isFailure,
        ).isTrue()
        assertThat(MailMoveStore(database, stores).list(account.id)).isEqualTo(emptyList())
        withOracleMoveTarget { assertThat(it.messageCount).isEqualTo(0) }
        testSubject.configureRole(key, MailFolderRole.TRASH, "Move fixture target")
        val queued = testSubject.enqueue(key, "Move fixture target", MailFolderRole.TRASH)
        testSubject.configureRole(key, MailFolderRole.TRASH, "INBOX")
        assertThat(testSubject.submit(queued, MailOperation(), false).state).isEqualTo(MailMoveState.COMPLETE)
        withOracleMoveTarget { assertThat(it.messageCount).isEqualTo(1) }
    }

    private fun storedSubject(uid: String, folder: String = "INBOX"): String? =
        stores.withStoredMessage(account.id, folder, uid) { it.subject }

    /** The decoded text/plain body of a stored message. */
    private fun storedPlainPart(uid: String, folder: String = "INBOX"): String =
        stores.withStoredMessage(account.id, folder, uid) {
            engineMessageExtractor.getTextFromPart(MimeUtility.findFirstPartByMimeType(it, "text/plain"))
        }.orEmpty()

    private fun prepareMoveSource(): MailMessageKey {
        deliver("Move fixture", "Move controlled body λ")
        withOracleInbox { inbox ->
            val target = inbox.store.getFolder("Move fixture target")
            if (!target.exists()) check(target.create(jakarta.mail.Folder.HOLDS_MESSAGES))
        }
        factory().open(account.id).use {
            it.refreshFolders()
            it.sync("INBOX")
            it.sync("Move fixture target")
        }
        val messages = PersistentLiveMailRepository(database, factory(), stores).messages(account.id, "INBOX")
        return MailMessageKey(account.id, "INBOX", messages.single { it.subject == "Move fixture" }.id)
    }

    private fun withOracleMoveTarget(block: (jakarta.mail.Folder) -> Unit) =
        withOracleInbox(expungeOnClose = false) { inbox ->
            inbox.store.getFolder("Move fixture target").use { target ->
                target.open(jakarta.mail.Folder.READ_WRITE)
                block(target)
            }
        }

    @Test
    fun `first sync posts nothing and a later sync with one new message posts one`() {
        deliver("Already there", "Old")
        val counts = mutableListOf<Int>()
        val testSubject = factory(newMail = NewMailNotifier { _, _, count -> counts += count })
        testSubject.open(account.id).use {
            it.refreshFolders()
            it.sync("INBOX")
        }
        assertThat(counts).isEqualTo(emptyList<Int>())
        testSubject.open(account.id).use { it.sync("INBOX") }
        assertThat(counts).isEqualTo(emptyList<Int>())
        deliver("Fresh", "New")
        testSubject.open(account.id).use { it.sync("INBOX") }
        assertThat(counts).isEqualTo(listOf(1))
    }

    @Test
    fun `first sync of an empty inbox does not hide the next arrival`() {
        val counts = mutableListOf<Int>()
        val testSubject = factory(newMail = NewMailNotifier { _, _, count -> counts += count })
        testSubject.open(account.id).use {
            it.refreshFolders()
            it.sync("INBOX")
        }
        deliver("First ever", "New")
        testSubject.open(account.id).use { it.sync("INBOX") }
        assertThat(counts).isEqualTo(listOf(1))
    }

    @Test
    fun `real IMAP discovers folders and persists initial incremental flags and deletion state`() {
        deliver("First", "First controlled body")
        val testSubject = factory()
        testSubject.open(account.id).use { session ->
            session.checkSettings()
            session.refreshFolders()
            session.sync("INBOX")
        }
        val storage = stores.backendStorage(account.id)
        val inbox = storage.getFolder("INBOX")
        val firstUid = inbox.getMessageServerIds().single()
        assertThat(storedSubject(firstUid)).isEqualTo("First")
        val firstBody = storedPlainPart(firstUid)
        assertThat(firstBody.trim()).isEqualTo("First controlled body")
        assertThat(Flag.X_DOWNLOADED_FULL in inbox.getMessageFlags(firstUid)).isTrue()
        deliver("Second", "Second controlled body")
        testSubject.open(account.id).use { it.sync("INBOX") }
        assertThat(inbox.getMessageServerIds().size).isEqualTo(2)
        assertThat(inbox.getMessageServerIds().contains(firstUid)).isTrue()
        withOracleInbox { folder ->
            folder.messages.first { it.subject == "First" }.setFlag(jakarta.mail.Flags.Flag.SEEN, true)
            folder.messages.first { it.subject == "Second" }.setFlag(jakarta.mail.Flags.Flag.DELETED, true)
            folder.expunge()
        }
        testSubject.open(account.id).use { it.sync("INBOX") }
        assertThat(inbox.getMessageServerIds()).isEqualTo(setOf(firstUid))
        assertThat(Flag.SEEN in inbox.getMessageFlags(firstUid)).isTrue()
        database.close()
        database = MailDatabase(directory.root.toPath().resolve("mail.sqlite"))
        val reopened = stores.backendStorage(account.id).getFolder("INBOX")
        assertThat(storedSubject(firstUid)).isEqualTo("First")
        val repository = PersistentLiveMailRepository(database, factory(), stores)
        assertThat(repository.folders(account.id).any { it.id == "INBOX" }).isTrue()
        assertThat(repository.messages(account.id, "INBOX").single().unread).isFalse()
        val content = repository.content(account.id, "INBOX", firstUid)
        assertThat(content.body.trim()).isEqualTo("First controlled body")
        assertThat(content.complete).isTrue()
        assertThat(logEvents).isEqualTo(0)
    }

    @Test
    fun `real SMTP delivers expected message and dot-stuffed body without logging content`() {
        val testSubject = factory()
        val message = MimeMessage.parseMimeMessage(
            raw("Outgoing", "Hello\r\n.A leading dot").byteInputStream(),
            true,
            silentEngineLogger,
        )
        testSubject.open(account.id).use { it.send(message) }
        assertThat(server.waitForIncomingEmail(5000, 1)).isTrue()
        val received = server.receivedMessages.single()
        assertThat(received.subject).isEqualTo("Outgoing")
        assertThat(received.content.toString().trim()).isEqualTo("Hello\r\n.A leading dot")
        assertThat(received.allRecipients.single().toString()).isEqualTo(RECIPIENT)
        assertThat(logEvents).isEqualTo(0)
    }

    @Test
    fun `persistent outbox delivers frozen MIME once through the real SMTP transport`() {
        val sessions = factory()
        val store = OutgoingMailStore(database)
        val draft = store.create(account.id)
        store.save(account.id, draft.id, RECIPIENT, "Outbox fixture", "Hello λ\r\n.A leading dot")
        val queued = store.queue(account, draft.id)
        val testSubject = OutgoingMailSender(store, SessionOutgoingTransport(sessions))
        assertThat(testSubject.send(account.id, draft.id)).isEqualTo(OutgoingState.SENT)
        assertThat(testSubject.send(account.id, draft.id)).isEqualTo(OutgoingState.SENT)
        assertThat(server.waitForIncomingEmail(5000, 1)).isTrue()
        val received = server.receivedMessages.single()
        assertThat(received.messageID).isEqualTo(queued.messageId)
        assertThat(received.subject).isEqualTo("Outbox fixture")
        assertThat(received.content.toString().trim()).isEqualTo("Hello λ\r\n.A leading dot")
        assertThat(received.allRecipients.single().toString()).isEqualTo(RECIPIENT)
        assertThat(logEvents).isEqualTo(0)
    }

    @Test
    fun `acceptance followed by lost local outcome does not blindly redeliver`() {
        val sessions = factory()
        val store = OutgoingMailStore(database)
        val draft = store.create(account.id)
        store.save(account.id, draft.id, RECIPIENT, "Uncertain fixture", "Controlled body")
        store.queue(account, draft.id)
        val transport = SessionOutgoingTransport(sessions)
        var attempts = 0
        val testSubject = OutgoingMailSender(store) { id, mime ->
            attempts++
            transport.send(id, mime)
            // Fault injection after the real SMTP server accepts; no reliable outcome reaches the sender.
            throw net.thunderbird.core.common.exception.MessagingException("Lost outcome fixture", true)
        }
        assertThat(testSubject.send(account.id, draft.id)).isEqualTo(OutgoingState.UNCERTAIN)
        assertThat(testSubject.send(account.id, draft.id)).isEqualTo(OutgoingState.UNCERTAIN)
        assertThat(attempts).isEqualTo(1)
        assertThat(server.receivedMessages.size).isEqualTo(1)
        assertThat(logEvents).isEqualTo(0)
    }

    @Test
    fun `unknown certificate and rejected credentials fail instead of creating successful mailbox state`() {
        val testSubject = factory(trusted = false)
        val certificateFailure = runCatching {
            testSubject.open(account.id).use { it.checkSettings() }
        }.exceptionOrNull()
        assertThat(certificateFailure).isNotNull().isInstanceOf(CertificateValidationException::class.java)
        accounts.replacePasswords(account.id, AccountPasswords("rejected-fixture", "rejected-fixture"))
        val authenticated = factory()
        val authenticationFailure = runCatching {
            authenticated.open(account.id).use { it.checkSettings() }
        }.exceptionOrNull()
        assertThat(authenticationFailure).isNotNull().isInstanceOf(AuthenticationFailedException::class.java)
        assertThat(stores.backendStorage(account.id).getFolderServerIds().isEmpty()).isTrue()
        assertThat(logEvents).isEqualTo(0)
    }

    @Test
    fun `interrupted connection fails synchronization and retains the previous cache`() {
        deliver("Cached", "Available offline")
        val testSubject = factory()
        testSubject.open(account.id).use {
            it.refreshFolders()
            it.sync("INBOX")
        }
        val folder = stores.backendStorage(account.id).getFolder("INBOX")
        val uid = folder.getMessageServerIds().single()
        val unavailablePort = java.net.ServerSocket(0).use { it.localPort }
        accounts.updateSync(account.id) { it.copy(incoming = it.incoming.copy(port = unavailablePort)) }
        assertThat(runCatching { testSubject.open(account.id).use { it.sync("INBOX") } }.isFailure).isTrue()
        assertThat(folder.getMessageServerIds()).isEqualTo(setOf(uid))
        assertThat(storedSubject(uid)).isEqualTo("Cached")
        assertThat(logEvents).isEqualTo(0)
    }

    @Test
    fun `explicit body fetch completes a message beyond the automatic download limit`() {
        val body = "Controlled large body\r\n".repeat(60000)
        deliver("Large fixture", body)
        val testSubject = factory()
        testSubject.open(account.id).use {
            it.refreshFolders()
            it.sync("INBOX")
        }
        val folder = stores.backendStorage(account.id).getFolder("INBOX")
        val uid = folder.getMessageServerIds().single()
        assertThat(Flag.X_DOWNLOADED_PARTIAL in folder.getMessageFlags(uid)).isTrue()
        testSubject.open(account.id).use { it.downloadMessage("INBOX", uid) }
        assertThat(Flag.X_DOWNLOADED_FULL in folder.getMessageFlags(uid)).isTrue()
        val part = storedPlainPart(uid)
        assertThat(part.replace("\r\n", "\n").trim())
            .isEqualTo(body.replace("\r\n", "\n").trim())
    }

    @Test
    fun `required STARTTLS refuses servers without the capability for receiving and sending`() {
        accounts.updateSync(account.id) {
            it.copy(
                incoming = it.incoming.copy(
                    port = server.imap.port,
                    connectionSecurity = ConnectionSecurity.STARTTLS_REQUIRED,
                ),
                outgoing = it.outgoing.copy(
                    port = server.smtp.port,
                    connectionSecurity = ConnectionSecurity.STARTTLS_REQUIRED,
                ),
            )
        }
        val testSubject = factory()
        val receivingFailure = runCatching { testSubject.open(account.id).use { it.checkSettings() } }.exceptionOrNull()
        assertThat(receivingFailure).isNotNull().isInstanceOf(MissingCapabilityException::class.java)
        val message = MimeMessage.parseMimeMessage(
            raw("Must not send", "Requires encryption").byteInputStream(),
            true,
            silentEngineLogger,
        )
        val sendingFailure = runCatching { testSubject.open(account.id).use { it.send(message) } }.exceptionOrNull()
        assertThat(sendingFailure).isNotNull().isInstanceOf(MissingCapabilityException::class.java)
        assertThat(server.receivedMessages.size).isEqualTo(0)
        assertThat(logEvents).isEqualTo(0)
    }

    @Test
    fun `a new account with many labels shows and stores its inbox without a manual refresh`() {
        val user = server.userManager.getUser("fixture")
        val hosts = server.managers.imapHostManager
        val labels = GMAIL_LIKE_FOLDERS
        labels.forEach { hosts.createMailbox(user, it) }
        try {
            repeat(INBOX_FIXTURE_COUNT) { deliver("Inbox fixture $it", "Body $it") }
            val repository = PersistentLiveMailRepository(database, factory(), stores)
            val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob())
            LiveMailViewModel(accounts, repository, scope).use { testSubject ->
                kotlinx.coroutines.runBlocking {
                    kotlinx.coroutines.withTimeout(60_000) {
                        testSubject.event(LiveMailEvent.OpenAccount(account.id))
                        val opened = testSubject.state.first { !it.busy }
                        assertThat(opened.notice).isEqualTo(null)
                        assertThat(opened.folders.map { it.id }.containsAll(labels + "INBOX")).isTrue()

                        testSubject.event(LiveMailEvent.OpenFolder(opened.folders.single { it.id == "INBOX" }))
                        val inbox = testSubject.state.first { !it.busy }
                        assertThat(inbox.notice).isEqualTo(null)
                        assertThat(inbox.messages.size).isEqualTo(INBOX_FIXTURE_COUNT)
                    }
                }
            }
            scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
            val stored = stores.backendStorage(account.id).getFolder("INBOX")
            assertThat(stored.getMessageServerIds().size).isEqualTo(INBOX_FIXTURE_COUNT)
        } finally {
            labels.reversed().forEach { name -> runCatching { hosts.deleteMailbox(user, name) } }
        }
    }

    @Test
    fun `an html message reaches the formatted viewer sanitized with its embedded picture`() {
        val koin = startHtmlKoin()
        try {
            val message = JakartaMessage(JakartaSession.getInstance(Properties()), HTML_FIXTURE.byteInputStream())
            server.userManager.getUser("fixture").deliver(message)
            val viewer = RecordingViewer()
            val repository = PersistentLiveMailRepository(database, factory(), stores, koin.get())
            val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob())
            LiveMailViewModel(accounts, repository, scope, htmlViewer = viewer).use { testSubject ->
                kotlinx.coroutines.runBlocking {
                    kotlinx.coroutines.withTimeout(60_000) {
                        testSubject.event(LiveMailEvent.OpenAccount(account.id))
                        val opened = testSubject.state.first { !it.busy }
                        testSubject.event(LiveMailEvent.OpenFolder(opened.folders.single { it.id == "INBOX" }))
                        val inbox = testSubject.state.first { !it.busy }
                        testSubject.event(
                            LiveMailEvent.OpenMessage(
                                inbox.messages.single {
                                    it.subject == "Formatted"
                                }.id,
                            ),
                        )
                        var reading = testSubject.state.first { !it.busy && it.content != null }
                        if (!reading.content!!.complete) {
                            testSubject.event(LiveMailEvent.Download)
                            reading = testSubject.state.first { !it.busy && it.content?.complete == true }
                        }
                        testSubject.event(LiveMailEvent.ShowFormatted())
                        kotlinx.coroutines.withTimeout(10_000) {
                            while (viewer.documents.isEmpty()) kotlinx.coroutines.delay(20)
                        }
                        assertThat(reading.notice).isEqualTo(null)
                    }
                }
            }
            scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
            val document = viewer.documents.single()
            val parsed = org.jsoup.Jsoup.parse(document.html)
            assertThat(document.subject).isEqualTo("Formatted")
            assertThat(parsed.select("script").size).isEqualTo(0)
            assertThat(parsed.select("[onclick]").size).isEqualTo(0)
            assertThat(parsed.select("img").map { it.attr("src").substringBefore(",") })
                .isEqualTo(listOf("data:image/png;base64", "https://images.example.invalid/remote.png"))
            assertThat(document.hasRemoteImages).isTrue()
            assertThat(parsed.select("a[href=https://example.invalid/page]").size).isEqualTo(1)
            // The real pipeline output, for check-pc.sh-style runs of the viewer helper.
            Files.createDirectories(Path.of("build/viewer-fixtures"))
            Files.writeString(Path.of("build/viewer-fixtures/greenmail.html"), document.html)
        } finally {
            org.koin.core.context.stopKoin()
        }
    }

    private fun startHtmlKoin(): org.koin.core.Koin {
        val testLogger = logger
        val koin = org.koin.core.context.startKoin {
            modules(
                net.thunderbird.app.composition.appCompositionDiModule,
                messageHtmlDiModule,
                org.koin.dsl.module {
                    single<net.thunderbird.components.core.logging.Logger> { testLogger }
                },
            )
        }.koin
        kotlinx.coroutines.runBlocking { initializeBundledFeatureFlags(koin) }
        return koin
    }

    private class RecordingViewer : MessageHtmlViewer {
        val documents = java.util.concurrent.CopyOnWriteArrayList<MessageHtmlDocument>()
        override val available = true
        override fun open(document: MessageHtmlDocument) {
            documents += document
        }
    }

    private fun factory(trusted: Boolean = true, newMail: NewMailNotifier = NewMailNotifier.None) =
        ForegroundMailSessionFactory(
            accounts,
            database,
            if (trusted) {
                JvmTrustedSocketFactory(systemTrustManager(trustedCertificates))
            } else {
                JvmTrustedSocketFactory()
            },
            logger,
            directory.root.toPath().resolve("mime"),
            stores = stores,
            newMail = newMail,
        )

    @Test
    fun `queued To Cc Bcc deliver to each mailbox without exposing blind recipients`() {
        server.setUser("copy@example.invalid", "copy", PASSWORD)
        server.setUser("blind@example.invalid", "blind", PASSWORD)
        val store = OutgoingMailStore(database)
        val draft = store.create(account.id)
        store.save(
            account.id,
            draft.id,
            RECIPIENT,
            "Recipient privacy",
            "Private fixture body",
            cc = "Copy <copy@example.invalid>",
            bcc = "Blind <blind@example.invalid>",
        )
        store.queue(account, draft.id)
        val testSubject = OutgoingMailSender(store, SessionOutgoingTransport(factory()))
        assertThat(testSubject.send(account.id, draft.id)).isEqualTo(OutgoingState.SENT)
        assertThat(server.waitForIncomingEmail(5000, 3)).isTrue()
        for (user in listOf("recipient", "copy", "blind")) {
            withOracleInbox(user) { folder ->
                val message = folder.messages.single()
                assertThat(message.subject).isEqualTo("Recipient privacy")
                assertThat(message.getHeader("Bcc")).isEqualTo(null)
                assertThat(message.getHeader("To").single()).isEqualTo(RECIPIENT)
                assertThat(message.getHeader("Cc").single()).isEqualTo("Copy <copy@example.invalid>")
                assertThat(message.allHeaders.toList().any { "blind@example.invalid" in it.value }).isFalse()
            }
        }
    }

    @Test
    fun `a queued attachment survives restart and arrives with its name type and bytes`() {
        val store = OutgoingMailStore(database)
        val draft = store.create(account.id)
        store.save(account.id, draft.id, RECIPIENT, "With attachment", "See the file")
        val bytes = ByteArray(5000) { (it * 31).toByte() }
        store.attach(account.id, draft.id, "report.pdf", "application/pdf", bytes)
        store.attach(account.id, draft.id, "notes.txt", "text/plain", "hello".toByteArray())
        store.queue(account, draft.id)

        // A second connection to the same file stands in for the app restarting: nothing is kept in memory.
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { reopened ->
            val sender = OutgoingMailSender(OutgoingMailStore(reopened), SessionOutgoingTransport(factory()))
            assertThat(sender.send(account.id, draft.id)).isEqualTo(OutgoingState.SENT)
        }
        assertThat(server.waitForIncomingEmail(5000, 1)).isTrue()
        withOracleInbox("recipient") { folder ->
            val message = folder.messages.single()
            val content = message.content as jakarta.mail.Multipart
            assertThat(content.count).isEqualTo(3)
            assertThat(content.getBodyPart(0).contentType.lowercase()).contains("text/plain")
            val pdf = content.getBodyPart(1)
            assertThat(pdf.fileName).isEqualTo("report.pdf")
            assertThat(pdf.contentType.lowercase()).contains("application/pdf")
            assertThat(pdf.disposition).isEqualTo("attachment")
            assertThat(pdf.inputStream.readBytes().toList()).isEqualTo(bytes.toList())
            val notes = content.getBodyPart(2)
            assertThat(notes.fileName).isEqualTo("notes.txt")
            assertThat(String(notes.inputStream.readBytes())).isEqualTo("hello")
        }
    }

    @Test
    fun `offline read and star changes survive restart and reconcile with actual IMAP flags`() {
        deliver("Actions", "Controlled action body")
        var repository = PersistentLiveMailRepository(database, factory(), stores)
        repository.refresh(account.id, "INBOX")
        val uid = repository.messages(account.id, "INBOX").single().id
        repository.changeFlag(account.id, "INBOX", uid, Flag.SEEN, true)
        repository.changeFlag(account.id, "INBOX", uid, Flag.FLAGGED, true)
        assertThat(repository.content(account.id, "INBOX", uid).summary.unread).isFalse()
        assertThat(repository.content(account.id, "INBOX", uid).summary.starred).isTrue()
        withOracleInbox { folder ->
            assertThat(folder.messages.single().isSet(jakarta.mail.Flags.Flag.SEEN)).isFalse()
            assertThat(folder.messages.single().isSet(jakarta.mail.Flags.Flag.FLAGGED)).isFalse()
        }
        database.close()
        database = MailDatabase(directory.root.toPath().resolve("mail.sqlite"))
        repository = PersistentLiveMailRepository(database, factory(), stores)
        assertThat(repository.pendingFlags(account.id)).isEqualTo(2)
        assertThat(repository.content(account.id, "INBOX", uid).summary.starred).isTrue()
        repository.refresh(account.id, "INBOX")
        assertThat(repository.pendingFlags(account.id)).isEqualTo(0)
        withOracleInbox { folder ->
            assertThat(folder.messages.single().isSet(jakarta.mail.Flags.Flag.SEEN)).isTrue()
            assertThat(folder.messages.single().isSet(jakarta.mail.Flags.Flag.FLAGGED)).isTrue()
        }
        repository.changeFlag(account.id, "INBOX", uid, Flag.SEEN, false)
        repository.changeFlag(account.id, "INBOX", uid, Flag.FLAGGED, false)
        repository.refresh(account.id, "INBOX")
        withOracleInbox { folder ->
            assertThat(folder.messages.single().isSet(jakarta.mail.Flags.Flag.SEEN)).isFalse()
            assertThat(folder.messages.single().isSet(jakarta.mail.Flags.Flag.FLAGGED)).isFalse()
        }
        assertThat(repository.content(account.id, "INBOX", uid).summary.unread).isTrue()
        assertThat(repository.content(account.id, "INBOX", uid).summary.starred).isFalse()
    }

    @Test
    fun `mailbox identity mismatch never applies queued flags to a reused UID and allows local discard`() {
        deliver("UID safety", "Controlled body")
        val testSubject = PersistentLiveMailRepository(database, factory(), stores)
        testSubject.refresh(account.id, "INBOX")
        val uid = testSubject.messages(account.id, "INBOX").single().id
        val folder = stores.backendStorage(account.id).getFolder("INBOX")
        val validity = checkNotNull(folder.getFolderExtraNumber("imapUidValidity"))
        folder.setFolderExtraNumber("imapUidValidity", validity + 1)
        testSubject.changeFlag(account.id, "INBOX", uid, Flag.FLAGGED, true)
        assertThat(runCatching { testSubject.refresh(account.id, "INBOX") }.isFailure).isTrue()
        assertThat(testSubject.pendingFlags(account.id)).isEqualTo(1)
        withOracleInbox { remote ->
            assertThat(remote.messages.single().isSet(jakarta.mail.Flags.Flag.FLAGGED)).isFalse()
        }
        assertThat(testSubject.content(account.id, "INBOX", uid).summary.starred).isFalse()
        testSubject.discardFlags(account.id)
        assertThat(testSubject.pendingFlags(account.id)).isEqualTo(0)
    }

    @Test
    fun `bulk assignments persist offline and reconcile each selected message after restart`() {
        deliver("Bulk one", "Controlled body")
        deliver("Bulk two", "Controlled body")
        var testSubject = PersistentLiveMailRepository(database, factory(), stores)
        testSubject.refresh(account.id, "INBOX")
        val keys = testSubject.messages(account.id, "INBOX").map { MailMessageKey(account.id, "INBOX", it.id) }
        testSubject.changeFlags(keys, Flag.SEEN, true)
        testSubject.changeFlags(keys, Flag.FLAGGED, true)
        assertThat(testSubject.pendingFlags(account.id)).isEqualTo(4)
        assertThat(testSubject.messages(account.id, "INBOX").all { !it.unread && it.starred }).isTrue()
        withOracleInbox { remote ->
            assertThat(remote.messages.none { it.isSet(jakarta.mail.Flags.Flag.FLAGGED) }).isTrue()
        }
        database.close()
        database = MailDatabase(directory.root.toPath().resolve("mail.sqlite"))
        testSubject = PersistentLiveMailRepository(database, factory(), stores)
        assertThat(testSubject.pendingFlags(account.id)).isEqualTo(4)
        val result = testSubject.syncQueuedFlags(listOf(account.id), MailOperation())
        assertThat(result).isEqualTo(FlagSyncResult(1, 0))
        assertThat(testSubject.pendingFlags(account.id)).isEqualTo(0)
        withOracleInbox { remote ->
            assertThat(remote.messages.size).isEqualTo(2)
            assertThat(
                remote.messages.all {
                    it.isSet(jakarta.mail.Flags.Flag.SEEN) && it.isSet(jakarta.mail.Flags.Flag.FLAGGED)
                },
            ).isTrue()
        }
    }

    @Test
    fun `invalid final bulk target rolls back all replacements and retains earlier queued decisions`() {
        deliver("Atomic batch", "Controlled body")
        val testSubject = PersistentLiveMailRepository(database, factory(), stores)
        testSubject.refresh(account.id, "INBOX")
        val uid = testSubject.messages(account.id, "INBOX").single().id
        val key = MailMessageKey(account.id, "INBOX", uid)
        testSubject.changeFlag(account.id, "INBOX", uid, Flag.FLAGGED, false)
        val before = PendingFlagStore(database, stores).list(account.id)
        assertThat(
            runCatching {
                testSubject.changeFlags(listOf(key, key.copy(uid = "absent")), Flag.FLAGGED, true)
            }.isFailure,
        ).isTrue()
        assertThat(PendingFlagStore(database, stores).list(account.id)).isEqualTo(before)
        assertThat(testSubject.messages(account.id, "INBOX").single().starred).isFalse()
    }

    @Test
    fun `acknowledging an older flag assignment cannot remove a newer local decision`() {
        deliver("Coalescing", "Controlled body")
        val repository = PersistentLiveMailRepository(database, factory(), stores)
        repository.refresh(account.id, "INBOX")
        val uid = repository.messages(account.id, "INBOX").single().id
        val testSubject = PendingFlagStore(database, stores)
        testSubject.enqueue(account.id, "INBOX", uid, Flag.FLAGGED, true)
        val old = testSubject.list(account.id).single()
        testSubject.enqueue(account.id, "INBOX", uid, Flag.FLAGGED, false)
        testSubject.acknowledge(account.id, old)
        assertThat(testSubject.list(account.id).single().enabled).isFalse()
        assertThat(repository.content(account.id, "INBOX", uid).summary.starred).isFalse()
        val latest = testSubject.list(account.id).single()
        testSubject.acknowledge(account.id, latest)
        assertThat(testSubject.list(account.id).isEmpty()).isTrue()
        assertThat(repository.content(account.id, "INBOX", uid).summary.starred).isFalse()
    }

    @Test
    fun `acknowledged flag is durable locally even before another network sync`() {
        deliver("Ack durability", "Controlled body")
        var repository = PersistentLiveMailRepository(database, factory(), stores)
        repository.refresh(account.id, "INBOX")
        val uid = repository.messages(account.id, "INBOX").single().id
        val actions = PendingFlagStore(database, stores)
        actions.enqueue(account.id, "INBOX", uid, Flag.FLAGGED, true)
        actions.acknowledge(account.id, actions.list(account.id).single())
        database.close()
        database = MailDatabase(directory.root.toPath().resolve("mail.sqlite"))
        repository = PersistentLiveMailRepository(database, factory(), stores)
        assertThat(repository.pendingFlags(account.id)).isEqualTo(0)
        assertThat(repository.content(account.id, "INBOX", uid).summary.starred).isTrue()
    }

    @Test
    fun `pending flags are account isolated and account removal cascades them`() {
        deliver("Isolation", "Controlled body")
        val repository = PersistentLiveMailRepository(database, factory(), stores)
        repository.refresh(account.id, "INBOX")
        val uid = repository.messages(account.id, "INBOX").single().id
        val testSubject = PendingFlagStore(database, stores)
        testSubject.enqueue(account.id, "INBOX", uid, Flag.FLAGGED, true)
        val other = account.copy(id = AccountIdFactory.create(), credentialKey = UUID.randomUUID().toString())
        AccountSettingsStorage(database).insert(other)
        val action = testSubject.list(account.id).single()
        assertThat(testSubject.list(other.id).isEmpty()).isTrue()
        testSubject.acknowledge(other.id, action)
        testSubject.discard(other.id)
        assertThat(testSubject.list(account.id).single()).isEqualTo(action)
        AccountSettingsStorage(database).delete(account.id)
        assertThat(testSubject.list(account.id).isEmpty()).isTrue()
    }

    @Test
    fun `reply draft survives reopen and SMTP retains threading and quoted body`() {
        val raw = "From: sender@example.invalid\r\nReply-To: recipient@example.invalid\r\nTo: $EMAIL\r\n" +
            "Subject: Response fixture\r\nMessage-ID: <response-parent@example.invalid>\r\n" +
            "References: <response-root@example.invalid>\r\nContent-Type: text/plain; charset=utf-8\r\n\r\nBody λ\r\n"
        server.userManager.getUser("fixture").deliver(
            JakartaMessage(JakartaSession.getInstance(Properties()), raw.byteInputStream()),
        )
        var repository = PersistentLiveMailRepository(database, factory(), stores)
        repository.refresh(account.id, "INBOX")
        val uid = repository.messages(account.id, "INBOX").single().id
        val draft = repository.respond(account.id, "INBOX", uid, ResponseMode.REPLY)
        database.close()
        database = MailDatabase(directory.root.toPath().resolve("mail.sqlite"))
        val store = OutgoingMailStore(database)
        assertThat(store.get(account.id, draft).inReplyTo).isEqualTo("<response-parent@example.invalid>")
        store.queue(account, draft)
        val testSubject = OutgoingMailSender(store, SessionOutgoingTransport(factory()))
        assertThat(testSubject.send(account.id, draft)).isEqualTo(OutgoingState.SENT)
        withOracleInbox("recipient") { folder ->
            val received = folder.messages.single()
            assertThat(received.subject).isEqualTo("Re: Response fixture")
            assertThat(received.getHeader("In-Reply-To").single()).isEqualTo("<response-parent@example.invalid>")
            assertThat(received.getHeader("References").single())
                .isEqualTo("<response-root@example.invalid> <response-parent@example.invalid>")
            assertThat(received.content.toString().contains("> Body λ")).isTrue()
        }
        repository = PersistentLiveMailRepository(database, factory(), stores)
        stores.backendStorage(account.id).getFolder("INBOX").setMessageFlag(uid, Flag.X_DOWNLOADED_FULL, false)
        val before = store.list(account.id).size
        assertThat(
            runCatching {
                repository.respond(account.id, "INBOX", uid, ResponseMode.FORWARD)
            }.isFailure,
        ).isTrue()
        assertThat(store.list(account.id).size).isEqualTo(before)
        stores.close()
    }

    @Test
    fun `message queued from the chosen identity carries its From Reply-To and signature through real SMTP`() {
        val store = OutgoingMailStore(database)
        val identities = UtIdentityStore(database)
        val work = StoredIdentity(
            "work",
            Identity("Work", "Work Name", "work@example.invalid", "Work sig", true, false, "reply@example.invalid"),
        )
        identities.save(account, listOf(identities.list(account).single(), work))
        val draft = store.create(account.id)
        store.save(account.id, draft.id, RECIPIENT, "Identity fixture", "Hello λ")
        identities.pick(draft.id, work)
        store.queue(account, draft.id, identities.forDraft(account, draft.id).identity)
        val testSubject = OutgoingMailSender(store, SessionOutgoingTransport(factory()))
        assertThat(testSubject.send(account.id, draft.id)).isEqualTo(OutgoingState.SENT)
        withOracleInbox("recipient") { folder ->
            val received = folder.messages.single()
            assertThat(received.from.single().toString()).isEqualTo("Work Name <work@example.invalid>")
            assertThat((received.replyTo.single() as InternetAddress).address).isEqualTo("reply@example.invalid")
            assertThat(received.content.toString().lines().joinToString("\n") { it.trimEnd() })
                .isEqualTo("Hello λ\n\n--\nWork sig")
        }
        assertThat(store.get(account.id, draft.id).body).isEqualTo("Hello λ")
    }

    @Test
    fun `acknowledged SMTP automatically files one private Sent copy retaining Bcc and threading`() {
        prepareSentFolder()
        server.setUser("blind@example.invalid", "blind", PASSWORD)
        val store = OutgoingMailStore(database)
        val draft = store.create(
            account.id,
            ResponseSeed(
                to = RECIPIENT,
                subject = "Sent privacy",
                body = "Body λ",
                inReplyTo = "<parent@example.invalid>",
                references = "<parent@example.invalid>",
            ),
        )
        store.save(account.id, draft.id, RECIPIENT, draft.subject, draft.body, bcc = "blind@example.invalid")
        store.queue(account, draft.id)
        val filer = SentCopyFiler(SentCopyStore(database, stores), assertedCopyTransport())
        val testSubject = OutgoingMailSender(store, SessionOutgoingTransport(factory()), filer)
        assertThat(testSubject.send(account.id, draft.id)).isEqualTo(OutgoingState.SENT)
        assertThat(filer.status(account.id, draft.id)?.state).isEqualTo(SentCopyState.SAVED)
        testSubject.send(account.id, draft.id)
        filer.file(account.id, draft.id)
        withOracleSent { folder ->
            val saved = folder.messages.single()
            assertThat(saved.isSet(jakarta.mail.Flags.Flag.SEEN)).isTrue()
            assertThat(saved.getHeader("Message-ID").single()).isEqualTo(draft.messageId)
            assertThat(saved.getHeader("Bcc").single()).isEqualTo("blind@example.invalid")
            assertThat(saved.getHeader("In-Reply-To").single()).isEqualTo("<parent@example.invalid>")
            assertThat(saved.content.toString().trim()).isEqualTo("Body λ")
        }
        withOracleInbox("recipient") { folder ->
            assertThat(folder.messages.single().getHeader("Bcc")).isEqualTo(null)
        }
    }

    @Test
    fun `lost copy result reconciles actual server copy without another APPEND or SMTP delivery`() {
        prepareSentFolder()
        val store = OutgoingMailStore(database)
        val draft = store.create(account.id)
        store.save(account.id, draft.id, RECIPIENT, "Lost copy result", "Body")
        store.queue(account, draft.id)
        val real = SessionSentCopyTransport(factory())
        var loseResult = true
        val filer = SentCopyFiler(SentCopyStore(database, stores)) { id, outgoing, claim, operation ->
            val result = real.save(id, outgoing, claim, operation)
            if (loseResult) {
                loseResult = false
                error("Synthetic result loss after actual APPEND")
            }
            result
        }
        val testSubject = OutgoingMailSender(store, SessionOutgoingTransport(factory()), filer)
        assertThat(testSubject.send(account.id, draft.id)).isEqualTo(OutgoingState.SENT)
        assertThat(filer.status(account.id, draft.id)?.state).isEqualTo(SentCopyState.UNKNOWN)
        withOracleSent { assertThat(it.messageCount).isEqualTo(1) }
        filer.file(account.id, draft.id)
        assertThat(filer.status(account.id, draft.id)?.state).isEqualTo(SentCopyState.SAVED)
        assertThat(filer.status(account.id, draft.id)?.hasUncertainAttempt).isEqualTo(true)
        testSubject.send(account.id, draft.id)
        withOracleSent { assertThat(it.messageCount).isEqualTo(1) }
        withOracleInbox("recipient") { assertThat(it.messageCount).isEqualTo(1) }
    }

    @Test
    fun `dropped wire APPEND acknowledgement recovers by search after database reopen`() {
        prepareSentFolder()
        val material = StartTlsMaterial(directory.root.toPath())
        StartTlsGateway(true, server.imap.port, material.context, dropAppendAcknowledgement = true).use { gateway ->
            accounts.updateSync(account.id) {
                it.copy(
                    incoming = settings(
                        "imap",
                        gateway.port,
                    ).copy(connectionSecurity = ConnectionSecurity.STARTTLS_REQUIRED),
                )
            }
            val sessions = ForegroundMailSessionFactory(
                accounts,
                database,
                JvmTrustedSocketFactory(systemTrustManager(material.trust)),
                logger,
                directory.root.toPath().resolve("wire-mime"),
                stores = stores,
            )
            val store = OutgoingMailStore(database)
            val draft = store.create(account.id)
            store.save(account.id, draft.id, RECIPIENT, "Wire acknowledgement loss", "Retained body λ")
            store.queue(account, draft.id)
            // SMTP retains its independently trusted TLS connection; only IMAP passes through the fault gateway.
            val filer = SentCopyFiler(SentCopyStore(database, stores), SessionSentCopyTransport(sessions))
            val testSubject = OutgoingMailSender(store, SessionOutgoingTransport(factory()), filer)
            assertThat(testSubject.send(account.id, draft.id)).isEqualTo(OutgoingState.SENT)
            assertThat(gateway.droppedAppendAcknowledgements.get()).isEqualTo(1)
            assertThat(filer.status(account.id, draft.id)?.state).isEqualTo(SentCopyState.UNKNOWN)
            withOracleSent { assertThat(it.messageCount).isEqualTo(1) }
            database.close()
            database = MailDatabase(directory.root.toPath().resolve("mail.sqlite"))
            val reopenedSessions = ForegroundMailSessionFactory(
                accounts,
                database,
                JvmTrustedSocketFactory(systemTrustManager(material.trust)),
                logger,
                directory.root.toPath().resolve("wire-mime"),
                stores = stores,
            )
            val recovered = SentCopyFiler(SentCopyStore(database, stores), SessionSentCopyTransport(reopenedSessions))
            assertThat(recovered.file(account.id, draft.id)?.state).isEqualTo(SentCopyState.SAVED)
            assertThat(recovered.status(account.id, draft.id)?.hasUncertainAttempt).isEqualTo(true)
            withOracleSent { folder ->
                assertThat(folder.messageCount).isEqualTo(1)
                assertThat(folder.messages.single().content.toString().trim()).isEqualTo("Retained body λ")
            }
            withOracleInbox("recipient") { assertThat(it.messageCount).isEqualTo(1) }
        }
    }

    @Test
    fun `authenticated truncated body sync preserves cached mail and recovers on reconnect`() {
        deliver("Existing cache", "Previously complete body")
        factory().open(account.id).use {
            it.refreshFolders()
            it.sync("INBOX")
        }
        val original = stores.backendStorage(account.id).getFolder("INBOX")
        val originalUid = original.getMessageServerIds().single()
        deliver("Interrupted new mail", "New body λ ".repeat(100))
        val material = StartTlsMaterial(directory.root.toPath())
        StartTlsGateway(true, server.imap.port, material.context, dropFetchBody = true).use { gateway ->
            accounts.updateSync(account.id) {
                it.copy(
                    incoming = settings(
                        "imap",
                        gateway.port,
                    ).copy(connectionSecurity = ConnectionSecurity.STARTTLS_REQUIRED),
                )
            }
            val sessions = ForegroundMailSessionFactory(
                accounts,
                database,
                JvmTrustedSocketFactory(systemTrustManager(material.trust)),
                logger,
                directory.root.toPath().resolve("interrupted-mime"),
                stores = stores,
            )
            val failure = runCatching { sessions.open(account.id).use { it.sync("INBOX") } }.exceptionOrNull()
            assertThat(failure).isNotNull()
            assertThat(gateway.truncatedFetchBodies.get()).isEqualTo(1)
            assertThat(storedSubject(originalUid)).isEqualTo("Existing cache")
            assertThat(Flag.X_DOWNLOADED_FULL in original.getMessageFlags(originalUid)).isTrue()
            val oldBody = storedPlainPart(originalUid)
            assertThat(oldBody.trim()).isEqualTo("Previously complete body")
            original.getMessageServerIds().filter { it != originalUid }.forEach {
                assertThat(Flag.X_DOWNLOADED_FULL in original.getMessageFlags(it)).isFalse()
            }
        }
        accounts.updateSync(account.id) { it.copy(incoming = settings("imap", server.imaps.port)) }
        database.close()
        database = MailDatabase(directory.root.toPath().resolve("mail.sqlite"))
        factory().open(account.id).use { it.sync("INBOX") }
        val recovered = stores.backendStorage(account.id).getFolder("INBOX")
        assertThat(recovered.getMessageServerIds().size).isEqualTo(2)
        val newUid = recovered.getMessageServerIds().single { it != originalUid }
        assertThat(Flag.X_DOWNLOADED_FULL in recovered.getMessageFlags(newUid)).isTrue()
        val body = storedPlainPart(newUid)
        assertThat(body.trim()).isEqualTo("New body λ ".repeat(100).trim())
        assertThat(logEvents).isEqualTo(0)
    }

    @Test
    fun `cancellation closes authenticated stalled body transfer and retains complete cached mail`() =
        stalledBodyTransfer { it.close() }

    @Test
    fun `credential replacement closes authenticated stalled transfer and preserves cached mail`() =
        stalledBodyTransfer { accounts.replacePasswords(account.id, AccountPasswords(PASSWORD, PASSWORD)) }

    private fun stalledBodyTransfer(interrupt: (MailOperation) -> Unit) {
        deliver("Cached before cancel", "Retained complete body")
        factory().open(account.id).use {
            it.refreshFolders()
            it.sync("INBOX")
        }
        val cached = stores.backendStorage(account.id).getFolder("INBOX")
        val uid = cached.getMessageServerIds().single()
        deliver("Stalled new mail", "Body λ ".repeat(100))
        val material = StartTlsMaterial(directory.root.toPath())
        StartTlsGateway(true, server.imap.port, material.context, stallFetchBody = true).use { gateway ->
            accounts.updateSync(account.id) {
                it.copy(
                    incoming = settings(
                        "imap",
                        gateway.port,
                    ).copy(connectionSecurity = ConnectionSecurity.STARTTLS_REQUIRED),
                )
            }
            val sessions = ForegroundMailSessionFactory(
                accounts,
                database,
                JvmTrustedSocketFactory(systemTrustManager(material.trust)),
                logger,
                directory.root.toPath().resolve("cancel-body-mime"),
                stores = stores,
            )
            val operation = MailOperation()
            val worker = Executors.newSingleThreadExecutor()
            try {
                val result = worker.submit<Throwable?> {
                    runCatching { sessions.open(account.id, operation).use { it.sync("INBOX") } }.exceptionOrNull()
                }
                check(gateway.bodyTransferStarted.await(3, TimeUnit.SECONDS))
                assertThat(result.isDone).isFalse()
                interrupt(operation)
                assertThat(result.get(3, TimeUnit.SECONDS)).isNotNull()
                check(gateway.clientConnectionClosed.await(3, TimeUnit.SECONDS))
                assertThat(storedSubject(uid)).isEqualTo("Cached before cancel")
                assertThat(Flag.X_DOWNLOADED_FULL in cached.getMessageFlags(uid)).isTrue()
                val body = storedPlainPart(uid)
                assertThat(body.trim()).isEqualTo("Retained complete body")
                assertThat(logEvents).isEqualTo(0)
            } finally {
                operation.close()
                worker.shutdownNow()
                check(worker.awaitTermination(3, TimeUnit.SECONDS))
            }
        }
    }

    @Test
    fun `existing provider Sent copy is found instead of appending another copy`() {
        prepareSentFolder()
        val store = OutgoingMailStore(database)
        val draft = store.create(account.id)
        store.save(account.id, draft.id, RECIPIENT, "Provider auto filing", "Body")
        store.queue(account, draft.id)
        val realSmtp = SessionOutgoingTransport(factory())
        val realCopy = SessionSentCopyTransport(factory())
        val filer = SentCopyFiler(SentCopyStore(database, stores), realCopy)
        val testSubject = OutgoingMailSender(store, { id, mime ->
            realSmtp.send(id, mime)
            realCopy.save(id, draft.id, SentCopyClaim("Sent", mime, true, draft.messageId), null)
        }, filer)
        assertThat(testSubject.send(account.id, draft.id)).isEqualTo(OutgoingState.SENT)
        withOracleSent { assertThat(it.messageCount).isEqualTo(1) }
        assertThat(filer.status(account.id, draft.id)?.state).isEqualTo(SentCopyState.SAVED)
    }

    private fun assertedCopyTransport(): SentCopyTransport {
        val real = SessionSentCopyTransport(factory())
        return SentCopyTransport { account, id, claim, operation ->
            try {
                real.save(account, id, claim, operation)
            } catch (failure: Exception) {
                throw AssertionError("Controlled Sent copy failed", failure)
            }
        }
    }

    private fun prepareSentFolder() {
        withOracleInbox { inbox ->
            val sent = inbox.store.getFolder("Sent")
            if (!sent.exists()) check(sent.create(jakarta.mail.Folder.HOLDS_MESSAGES))
        }
        PersistentLiveMailRepository(database, factory(), stores).refresh(account.id, null)
        SentCopyStore(database, stores).configure(account.id, "Sent")
    }

    private fun withOracleSent(block: (jakarta.mail.Folder) -> Unit) = withOracleInbox { inbox ->
        inbox.store.getFolder("Sent").use { sent ->
            sent.open(jakarta.mail.Folder.READ_WRITE)
            block(sent)
        }
    }

    @Test
    fun `empty folder deletes every message of that folder on the server and in the cache and nothing else`() {
        deliver("Keep", "Inbox body")
        fillFolder("Trash", "Gone one", "Gone two")
        val repository = PersistentLiveMailRepository(database, factory(), stores)
        repository.refresh(account.id, null)
        repository.refresh(account.id, "INBOX")
        repository.refresh(account.id, "Trash")
        assertThat(repository.messages(account.id, "Trash").size).isEqualTo(2)
        val queuedBefore = PendingFlagStore(database, stores)
        queuedBefore.enqueue(account.id, "Trash", repository.messages(account.id, "Trash").first().id, Flag.SEEN, true)

        repository.emptyFolder(account.id, "Trash", MailOperation())

        assertThat(repository.messages(account.id, "Trash").size).isEqualTo(0)
        assertThat(repository.messages(account.id, "INBOX").map { it.subject }).isEqualTo(listOf("Keep"))
        assertThat(repository.pendingFlags(account.id)).isEqualTo(0)
        withOracleFolder("Trash") { assertThat(it.messageCount).isEqualTo(0) }
        withOracleInbox { assertThat(it.messageCount).isEqualTo(1) }
    }

    @Test
    fun `mark all read queues the unread messages of only the open folder`() {
        deliver("Inbox unread", "Inbox body")
        fillFolder("Trash", "Trash one", "Trash two")
        val repository = PersistentLiveMailRepository(database, factory(), stores)
        repository.refresh(account.id, null)
        repository.refresh(account.id, "INBOX")
        repository.refresh(account.id, "Trash")
        val read = repository.messages(account.id, "Trash").first().id
        PendingFlagStore(database, stores).enqueue(account.id, "Trash", read, Flag.SEEN, true)
        PendingFlagStore(
            database,
            stores,
        ).acknowledge(account.id, PendingFlagStore(database, stores).list(account.id).single())

        assertThat(repository.markAllRead(account.id, "Trash")).isEqualTo(1)

        val queued = PendingFlagStore(database, stores).list(account.id)
        assertThat(queued.map { it.folder }).isEqualTo(listOf("Trash"))
        assertThat(queued.single().flag).isEqualTo(Flag.SEEN)
        assertThat(queued.single().enabled).isTrue()
        assertThat(repository.messages(account.id, "Trash").none { it.unread }).isTrue()
        assertThat(repository.messages(account.id, "INBOX").single().unread).isTrue()
        assertThat(repository.markAllRead(account.id, "Trash")).isEqualTo(0)
    }

    private fun fillFolder(name: String, vararg subjects: String) {
        withOracleInbox { inbox ->
            val folder = inbox.store.getFolder(name)
            if (!folder.exists()) check(folder.create(jakarta.mail.Folder.HOLDS_MESSAGES))
            val messages = subjects.map {
                JakartaMessage(
                    JakartaSession.getInstance(Properties()),
                    raw(it, "Body of $it", EMAIL).byteInputStream(),
                )
            }
            folder.appendMessages(messages.toTypedArray())
        }
    }

    private fun withOracleFolder(name: String, block: (jakarta.mail.Folder) -> Unit) = withOracleInbox { inbox ->
        inbox.store.getFolder(name).use { folder ->
            folder.open(jakarta.mail.Folder.READ_WRITE)
            block(folder)
        }
    }

    private fun deliver(subject: String, body: String) {
        val message =
            JakartaMessage(JakartaSession.getInstance(Properties()), raw(subject, body, EMAIL).byteInputStream())
        server.userManager.getUser("fixture").deliver(message)
    }

    private fun withOracleInbox(
        user: String = "fixture",
        expungeOnClose: Boolean = true,
        block: (jakarta.mail.Folder) -> Unit,
    ) {
        val context = javax.net.ssl.SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(systemTrustManager(trustedCertificates)), null)
        }
        val properties = Properties().apply {
            put("mail.imaps.ssl.socketFactory", context.socketFactory)
            put("mail.imaps.ssl.checkserveridentity", "true")
        }
        JakartaSession.getInstance(properties).getStore("imaps").use { store ->
            store.connect("localhost", server.imaps.port, user, PASSWORD)
            val folder = store.getFolder("INBOX")
            folder.open(jakarta.mail.Folder.READ_WRITE)
            try {
                block(folder)
            } finally {
                folder.close(expungeOnClose)
            }
        }
    }

    private fun settings(type: String, port: Int) = ServerSettings(
        type,
        "localhost",
        port,
        ConnectionSecurity.SSL_TLS_REQUIRED,
        AuthType.PLAIN,
        "fixture",
        null,
        null,
    )

    companion object {
        private const val EMAIL = "fixture@example.invalid"
        private const val RECIPIENT = "recipient@example.invalid"
        private const val PASSWORD = "fixture-password"
        private const val INBOX_FIXTURE_COUNT = 30
        private val GMAIL_LIKE_FOLDERS = listOf(
            "[Gmail]",
            "[Gmail].All Mail",
            "[Gmail].Drafts",
            "[Gmail].Important",
            "[Gmail].Sent Mail",
            "[Gmail].Spam",
            "[Gmail].Starred",
            "[Gmail].Trash",
            "Projects",
            "Projects.Alpha",
            "Projects.Beta",
        ) + (1..20).map { "Label %02d".format(it) }
        private lateinit var server: GreenMail
        private lateinit var trustedCertificates: KeyStore

        @BeforeClass
        @JvmStatic
        fun startControlledServer() {
            trustedCertificates = ControlledTlsFixture.trust
            server = GreenMail(
                arrayOf(
                    ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_IMAPS),
                    ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_SMTPS),
                    ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_IMAP),
                    ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_SMTP),
                ),
            )
            server.start()
            server.setUser(EMAIL, "fixture", PASSWORD)
            server.setUser(RECIPIENT, "recipient", PASSWORD)
        }

        @AfterClass
        @JvmStatic
        fun stopControlledServer() {
            if (::server.isInitialized) server.stop()
        }

        // 1x1 green PNG.
        private const val PNG = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGNg+M8AAAICAQB7" +
            "CYF4AAAAAElFTkSuQmCC"
        private val HTML_FIXTURE =
            "From: $EMAIL\r\nTo: $RECIPIENT\r\nSubject: Formatted\r\nMessage-ID: <html-fixture@example.invalid>\r\n" +
                "MIME-Version: 1.0\r\nContent-Type: multipart/related; boundary=REL\r\n\r\n" +
                "--REL\r\nContent-Type: text/html; charset=utf-8\r\n\r\n" +
                "<html><head><style>h1{color:#246}</style><script>document.title=1</script></head><body>" +
                "<h1>Formatted fixture</h1><p onclick=\"x()\">Plain <b>bold</b> <i>italic</i> and a " +
                "<a href=\"https://example.invalid/page\">link</a>.</p>" +
                "<p><img src=\"cid:green@example.invalid\" width=\"48\" height=\"48\" alt=\"embedded\"></p>" +
                "<p><img src=\"https://images.example.invalid/remote.png\" alt=\"remote\"></p>" +
                "</body></html>\r\n" +
                "--REL\r\nContent-Type: image/png\r\nContent-ID: <green@example.invalid>\r\n" +
                "Content-Transfer-Encoding: base64\r\n\r\n$PNG\r\n--REL--\r\n"

        private fun raw(subject: String, body: String, recipient: String = RECIPIENT): String =
            "From: $EMAIL\r\nTo: $recipient\r\nSubject: $subject\r\n" +
                "Message-ID: <${UUID.randomUUID()}@example.invalid>\r\n" +
                "Content-Type: text/plain; charset=utf-8\r\nContent-Transfer-Encoding: 8bit\r\n\r\n$body\r\n"
    }
}
