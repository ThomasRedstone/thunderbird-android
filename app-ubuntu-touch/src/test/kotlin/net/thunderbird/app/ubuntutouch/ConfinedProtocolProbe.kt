package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.CertificateValidationException
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.util.UUID
import net.thunderbird.components.core.logging.DefaultLogger
import net.thunderbird.components.core.logging.LogEvent
import net.thunderbird.components.core.logging.LogLevel
import net.thunderbird.components.core.logging.LogSink
import net.thunderbird.core.featureflag.FeatureFlagProvider
import net.thunderbird.core.featureflag.FeatureFlagResult
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory

/** Opt-in device integration probe. Fixture trust is injected only here; production trust is never modified. */
object ConfinedProtocolProbe {
    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size in setOf(2, 5, 6, 7, 8, 9, 10))
        val label = Files.readString(Path.of("/proc/self/attr/current")).trim().trimEnd('\u0000')
        check(label == "${args[0]} (enforce)")
        if (args.size == 2) verifyRestart(Path.of(args[1])) else prepare(args)
    }

    private fun checkCachedSearch(repository: LiveMailRepository, account: net.thunderbird.feature.account.AccountId) {
        check(repository.search(account, "INBOX", "CONTROLLED body", {}).size == 1)
        check(repository.search(account, "INBOX", "absent-search-term", {}).isEmpty())
        check(repository.search(account, "INBOX", "", {}).size == 1)
        check(repository.searchAccount(account, "CONTROLLED body", {}).single().folder.id == "INBOX")
        check(repository.searchAccounts(listOf(account, account), "CONTROLLED body", {}).single().account == account)
        println("Native offline cached subject/body search: PASS")
    }

    private fun parent() = Path.of(System.getProperty("user.home"), ".cache", "mail-demo.thomasredstone", "probes")

    private fun prepare(args: Array<String>) {
        val retain = args.size >= 6
        if (retain) require(args[5] == "retain-for-restart")
        val security = if (args.size >= 7) {
            require(args[6] == "starttls")
            ConnectionSecurity.STARTTLS_REQUIRED
        } else {
            ConnectionSecurity.SSL_TLS_REQUIRED
        }
        if (args.size >= 8) require(args[7] == "flags")
        if (args.size >= 9) require(args[8] == "reply")
        if (args.size == 10) require(args[9] == "sent")
        Files.createDirectories(parent())
        val directory = Files.createTempDirectory(parent(), "protocol-runtime-")
        val account = UtMailAccount(
            AccountIdFactory.create(),
            "Controlled device mailbox",
            "fixture@example.invalid",
            settings("imap", args[1], args[2].toInt(), security),
            settings("smtp", args[1], args[3].toInt(), security),
            UUID.randomUUID().toString(),
        )
        var prepared = false
        try {
            checkNetwork(directory, account, Path.of(args[4]), args.size >= 8, args.size >= 9, args.size == 10)
            if (retain) Files.writeString(directory.resolve("protocol.fixture"), "controlled-device-protocol-v1")
            if (args.size >= 8) Files.writeString(directory.resolve("flags.fixture"), "read-starred")
            if (args.size >= 9) Files.writeString(directory.resolve("reply.fixture"), "threaded-reply")
            if (args.size == 10) Files.writeString(directory.resolve("sent.fixture"), "server-copy")
            prepared = true
        } finally {
            if (!retain || !prepared) cleanup(directory, account.id)
        }
        if (retain) println("PREPARED_FIXTURE=$directory")
        println("Enforcing profile, protected account, TLS IMAP/cache/reopen and guarded SMTP acceptance: PASS")
    }

    private fun verifyRestart(requested: Path) {
        val directory = requested.toAbsolutePath().normalize()
        require(directory.parent == parent() && directory.fileName.toString().startsWith("protocol-runtime-"))
        check(Files.readString(directory.resolve("protocol.fixture")) == "controlled-device-protocol-v1")
        val id = MailDatabase(directory.resolve("mail.sqlite")).use { manager(it).findAll().single().id }
        try {
            var logs = 0
            val logger = DefaultLogger(object : LogSink {
                override val level = LogLevel.VERBOSE
                override fun log(event: LogEvent) {
                    logs++
                }
            })
            val stores = UtMessageStoreProvider(directory, logger)
            MailDatabase(directory.resolve("mail.sqlite")).use { database ->
                val manager = manager(database)
                val passwords = manager.passwords(id)
                check(passwords.incoming == PASSWORD && passwords.outgoing == PASSWORD)
                val sessions = ForegroundMailSessionFactory(
                    manager,
                    database,
                    JvmTrustedSocketFactory(),
                    logger,
                    directory.resolve("mime"),
                    stores = stores,
                )
                val repository = PersistentLiveMailRepository(database, sessions, stores)
                checkCachedSearch(repository, id)
                val message = repository.messages(id, "INBOX").single()
                if (Files.exists(directory.resolve("flags.fixture"))) {
                    check(!message.unread && message.starred)
                }
                check(repository.content(id, "INBOX", message.id).body.trim() == "Controlled incoming body")
                // Thunderbird's Outbox took the message, so the app's own draft row is gone.
                check(OutgoingMailStore(database).list(id).isEmpty())
            }
            stores.close()
            check(logs == 0)
        } finally {
            cleanup(directory, id)
        }
        println("Fresh JVM protected credentials, cached body and outbox reopen with test servers stopped: PASS")
    }

    private fun cleanup(directory: Path, id: AccountId) {
        // Retain the private index if cleanup fails; never lose a created protected identity's reference.
        MailDatabase(directory.resolve("mail.sqlite")).use { database ->
            val manager = manager(database)
            if (manager.findById(id) != null) manager.delete(id)
            check(manager.cleanupUnusedCredentials()) { "Fixture credential cleanup pending; retain index" }
        }
        check(directory.toFile().deleteRecursively())
    }

    private fun factory(
        manager: UtAccountManager,
        database: MailDatabase,
        sockets: JvmTrustedSocketFactory,
        logger: DefaultLogger,
        mime: Path,
        stores: UtMessageStoreProvider,
    ) = ForegroundMailSessionFactory(manager, database, sockets, logger, mime, stores = stores)

    private fun checkNetwork(
        directory: Path,
        account: UtMailAccount,
        certificate: Path,
        flags: Boolean,
        reply: Boolean,
        sent: Boolean,
    ) {
        var logs = 0
        val logger = DefaultLogger(object : LogSink {
            override val level = LogLevel.VERBOSE
            override fun log(event: LogEvent) {
                logs++
            }
        })
        val trust = fixtureTrust(certificate)
        val path = directory.resolve("mail.sqlite")
        val mime = directory.resolve("mime")
        val stores = UtMessageStoreProvider(directory, logger)
        MailDatabase(path).use { database ->
            val manager = manager(database)
            manager.createWithPasswords(account, AccountPasswords(PASSWORD, PASSWORD))
            val untrusted = factory(manager, database, JvmTrustedSocketFactory(), logger, mime, stores)
            val rejection = runCatching { untrusted.open(account.id).use { it.checkSettings() } }.exceptionOrNull()
            check(rejection is CertificateValidationException) { "Unknown fixture certificate must be rejected" }
            val sessions =
                factory(manager, database, JvmTrustedSocketFactory(systemTrustManager(trust)), logger, mime, stores)
            sessions.open(account.id).use {
                it.checkSettings()
                it.refreshFolders()
                it.sync("INBOX")
            }
            val repository = PersistentLiveMailRepository(database, sessions, stores)
            checkCachedSearch(repository, account.id)
            if (flags) checkFlagActions(repository, account.id)
            val message = repository.messages(account.id, "INBOX").single()
            check(message.subject == "Device controlled inbox")
            check(repository.content(account.id, "INBOX", message.id).body.trim() == "Controlled incoming body")
            sendFixture(
                database, manager, stores, account,
                JvmTrustedSocketFactory(
                    systemTrustManager(trust),
                ),
                logger, mime, reply, sent,
            )
        }
        MailDatabase(path).use { database ->
            val manager = manager(database)
            check(manager.passwords(account.id).incoming == PASSWORD)
            val sessions = factory(manager, database, JvmTrustedSocketFactory(), logger, mime, stores)
            val repository = PersistentLiveMailRepository(database, sessions, stores)
            val message = repository.messages(account.id, "INBOX").single()
            check(repository.content(account.id, "INBOX", message.id).body.trim() == "Controlled incoming body")
            check(OutgoingMailStore(database).list(account.id).isEmpty())
        }
        stores.close()
        check(logs == 0)
    }

    private fun sendFixture(
        database: MailDatabase,
        manager: UtAccountManager,
        stores: UtMessageStoreProvider,
        account: UtMailAccount,
        sockets: JvmTrustedSocketFactory,
        logger: DefaultLogger,
        mime: Path,
        reply: Boolean,
        sent: Boolean,
    ) {
        val outgoing = OutgoingMailStore(database)
        val draft = if (reply) {
            val repository =
                PersistentLiveMailRepository(
                    database,
                    factory(manager, database, sockets, logger, mime, stores),
                    stores,
                )
            val uid = repository.messages(account.id, "INBOX").single().id
            val id = repository.respond(account.id, "INBOX", uid, ResponseMode.REPLY)
            outgoing.get(account.id, id).also {
                check(it.inReplyTo == "<native-parent@example.invalid>")
                check(it.references == "<native-root@example.invalid> <native-parent@example.invalid>")
                check(it.body.contains("> Controlled incoming body"))
            }
        } else {
            outgoing.create(account.id)
        }
        outgoing.save(
            account.id,
            draft.id,
            "recipient@example.invalid",
            if (reply) draft.subject else "Device queued outgoing",
            "Phone body λ\r\n.A leading dot",
        )
        // Thunderbird's controller and Outbox send it and file the Sent copy, as the app does.
        val shared = buildUtSharedSync(
            ut = manager,
            stores = stores,
            database = database,
            sockets = sockets,
            oauth = null,
            logger = logger,
            featureFlags = FeatureFlagProvider { FeatureFlagResult.Disabled },
            newMail = NewMailNotifier { _, _, _ -> },
        )
        try {
            shared.begin(account.id).use { it.refreshFolders() }
            SentCopyStore(database, stores).seed(account.id, if (sent) "Sent" else NO_FOLDER)
            val outbox = SharedComposerOutbox(shared, outgoing, manager, ComposerDraftMirror(database, shared))
            val queued = outbox.queue(account, draft.id, null)
            check(outbox.send(account.id, queued.id, MailOperation(), false, false) == "Sent")
            check(outbox.list(account.id).isEmpty())
        } finally {
            shared.close()
        }
        if (reply) println("Native reply seeding, quoted body, preserved threading and SMTP acceptance: PASS")
        if (sent) println("Native automatic Sent copy through Thunderbird's controller: PASS")
    }

    private fun fixtureTrust(certificate: Path): KeyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
        load(null, null)
        Files.newInputStream(certificate).use {
            setCertificateEntry("fixture", CertificateFactory.getInstance("X.509").generateCertificate(it))
        }
    }

    private fun checkFlagActions(repository: PersistentLiveMailRepository, account: AccountId) {
        val uid = repository.messages(account, "INBOX").single().id
        repository.changeFlag(account, "INBOX", uid, net.thunderbird.core.common.mail.Flag.SEEN, true)
        repository.changeFlag(account, "INBOX", uid, net.thunderbird.core.common.mail.Flag.FLAGGED, true)
        check(repository.pendingFlags(account) == 2)
        check(!repository.content(account, "INBOX", uid).summary.unread)
        check(repository.content(account, "INBOX", uid).summary.starred)
        repository.refresh(account, "INBOX")
        check(repository.pendingFlags(account) == 0)
        check(!repository.content(account, "INBOX", uid).summary.unread)
        check(repository.content(account, "INBOX", uid).summary.starred)
        println("Native queued read/star flags and foreground reconciliation: PASS")
    }

    private fun manager(database: MailDatabase) = UtAccountManager(
        AccountSettingsStorage(database),
        SignonCredentialStore(SignonIdentityIndex(database)),
    )

    private fun settings(type: String, host: String, port: Int, security: ConnectionSecurity) = ServerSettings(
        type,
        host,
        port,
        security,
        AuthType.PLAIN,
        "fixture",
        null,
        null,
    )

    private const val PASSWORD = "device-fixture-password"
}
