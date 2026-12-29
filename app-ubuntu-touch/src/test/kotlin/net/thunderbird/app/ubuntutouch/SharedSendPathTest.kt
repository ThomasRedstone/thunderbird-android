package net.thunderbird.app.ubuntutouch

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.hasSize
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.ssl.PlainSocketFactory
import com.fsck.k9.mail.ssl.TrustedSocketFactory
import com.fsck.k9.mail.ssl.createPlainSocket
import com.fsck.k9.message.DraftIdentityHeader
import com.fsck.k9.message.DraftMessageFormat
import com.icegreen.greenmail.util.GreenMail
import com.icegreen.greenmail.util.ServerSetup
import java.net.Socket
import java.security.KeyStore
import java.util.Properties
import java.util.UUID
import net.thunderbird.components.core.logging.DefaultLogger
import net.thunderbird.components.core.logging.LogEvent
import net.thunderbird.components.core.logging.LogLevel
import net.thunderbird.components.core.logging.LogSink
import net.thunderbird.core.android.account.Identity
import net.thunderbird.core.android.account.QuoteStyle
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.core.featureflag.FeatureFlagProvider
import net.thunderbird.core.featureflag.FeatureFlagResult
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.folder.LegacyFolderIdFactory
import net.thunderbird.feature.mail.message.composer.response.DraftContentReader
import org.junit.After
import org.junit.AfterClass
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import jakarta.mail.Session as JakartaSession

/** Sending through Thunderbird's controller and Outbox, against a real SMTP and IMAP server. */
class SharedSendPathTest {
    @get:Rule val directory = TemporaryFolder()
    private lateinit var database: MailDatabase
    private lateinit var accounts: UtAccountManager
    private lateinit var account: UtMailAccount
    private var previousMimeDirectory: java.io.File? = null
    private val logger = DefaultLogger(object : LogSink {
        override val level: LogLevel = LogLevel.VERBOSE
        override fun log(event: LogEvent) = Unit
    })
    private val stores by lazy { UtMessageStoreProvider(directory.root.toPath(), logger) }
    private val engines = mutableListOf<UtSharedSync>()

    @Volatile private var offline = false
    private val sockets by lazy {
        object : TrustedSocketFactory, PlainSocketFactory {
            private val delegate = JvmTrustedSocketFactory(systemTrustManager(trustedCertificates))
            override fun createPlainSocket(): Socket = check(delegate.createPlainSocket())
            override fun createSocket(socket: Socket?, host: String, port: Int, clientCertificateAlias: String?) =
                check(delegate.createSocket(socket, host, port, clientCertificateAlias))

            private fun check(socket: Socket): Socket {
                if (offline) throw java.io.IOException("offline fixture")
                return socket
            }
        }
    }

    @Before
    fun setupAccount() {
        server.purgeEmailFromAllMailboxes()
        // The controller's draft operations take their logger from Koin.
        val testLogger = logger
        org.koin.core.context.startKoin {
            modules(
                org.koin.dsl.module { single<net.thunderbird.components.core.logging.Logger> { testLogger } },
            )
        }
        previousMimeDirectory = BinaryTempFileBody.getTempDirectory()
        BinaryTempFileBody.setTempDirectory(directory.newFolder("mime"))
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
        withOracleStore {
            it.getFolder("Sent").takeUnless { f -> f.exists() }?.create(jakarta.mail.Folder.HOLDS_MESSAGES)
        }
    }

    @After
    fun tearDown() {
        org.koin.core.context.stopKoin()
        engines.forEach { it.close() }
        reopened.forEach { it.close() }
        stores.close()
        database.close()
        BinaryTempFileBody.setTempDirectory(previousMimeDirectory)
    }

    private val reopened = mutableListOf<UtMessageStoreProvider>()

    private fun engine(provider: UtMessageStoreProvider = stores): UtSharedSync = buildUtSharedSync(
        ut = accounts,
        stores = provider,
        database = database,
        sockets = sockets,
        oauth = null,
        logger = logger,
        featureFlags = FeatureFlagProvider { FeatureFlagResult.Disabled },
        newMail = NewMailNotifier { _, _, _ -> },
    ).also { engines += it }

    private val drafts by lazy { OutgoingMailStore(database) }

    /** An engine whose folder list is known, with [sentFolder] chosen for the Sent copy. */
    private fun ready(
        sentFolder: String = "Sent",
        provider: UtMessageStoreProvider = stores,
    ): Pair<UtSharedSync, ComposerOutbox> {
        val shared = engine(provider)
        shared.begin(account.id).use { it.refreshFolders() }
        SentCopyStore(database, provider).seed(account.id, sentFolder)
        return shared to SharedComposerOutbox(shared, drafts, accounts, ComposerDraftMirror(database, shared))
    }

    private fun queue(outbox: ComposerOutbox, subject: String = "Hello"): OutgoingMail {
        val draft = drafts.create(account.id, ResponseSeed(to = RECIPIENT, subject = subject, body = "Body text"))
        return outbox.queue(account, draft.id, null)
    }

    private fun send(outbox: ComposerOutbox, id: String, retry: Boolean = false, acknowledge: Boolean = false) =
        outbox.send(account.id, id, MailOperation(), retry, acknowledge)

    @Test
    fun `a queued message is sent once through the controller and the Sent copy is filed once`() {
        val (_, outbox) = ready()
        val queued = queue(outbox)
        assertThat(queued.state).isEqualTo(OutgoingState.QUEUED)
        // Queuing alone sends nothing.
        assertThat(delivered()).hasSize(0)

        send(outbox, queued.id)
        assertThat(delivered()).hasSize(1)
        assertThat(delivered()).isEqualTo(listOf("Hello"))
        assertThat(outbox.list(account.id)).isEmpty()
        assertThat(sentCopies()).isEqualTo(1)

        // A second send finds nothing to send and files nothing more.
        send(outbox, queued.id)
        assertThat(delivered()).hasSize(1)
        assertThat(sentCopies()).isEqualTo(1)
    }

    @Test
    fun `no Sent copy is filed when the account keeps none`() {
        val (_, outbox) = ready(NO_FOLDER)
        val queued = queue(outbox)
        send(outbox, queued.id)
        assertThat(delivered()).hasSize(1)
        assertThat(sentCopies()).isEqualTo(0)
        assertThat(outbox.list(account.id)).isEmpty()
    }

    @Test
    fun `a failed send stays in the Outbox with its error, survives a restart and is never sent on its own`() {
        val (first, outbox) = ready()
        val queued = queue(outbox)
        offline = true
        send(outbox, queued.id).also { assertThat(it.orEmpty()).contains("Not sent") }
        offline = false
        assertThat(delivered()).hasSize(0)
        val failed = checkNotNull(outbox.find(account.id, queued.id))
        assertThat(failed.state).isEqualTo(OutgoingState.FAILED)
        assertThat(failed.error).isNotNull()

        // A restart: the first engine and stores are gone; a new pair is built over the same files.
        first.close()
        stores.close()
        val provider = UtMessageStoreProvider(directory.root.toPath(), logger).also { reopened += it }
        val (_, restarted) = ready(provider = provider)
        assertThat(restarted.find(account.id, queued.id)?.state).isEqualTo(OutgoingState.FAILED)

        // Sending again without the user's retry leaves the failed message alone.
        send(restarted, queued.id)
        assertThat(delivered()).hasSize(0)

        // The user's retry sends it, once.
        send(restarted, queued.id, retry = true)
        assertThat(delivered()).hasSize(1)
        assertThat(restarted.list(account.id)).isEmpty()
    }

    @Test
    fun `an attempt interrupted mid-send is parked as uncertain and only goes out after an explicit decision`() {
        val (shared, outbox) = ready()
        val queued = queue(outbox)
        // What a crash during SMTP leaves behind: the attempt marker, no outcome.
        val folder = checkNotNull(shared.outbox.let { UtOutboxFolders(stores).find(account.id) })
        val uid = stores.database(account.id).execute(false) { db ->
            db.rawQuery(
                "SELECT uid FROM messages WHERE folder_id = ?",
                arrayOf(LegacyFolderIdFactory.toLegacyId(folder).toString()),
            )
                .use {
                    it.moveToFirst()
                    it.getString(0).orEmpty()
                }
        }
        stores.get(account.id).setMessageFlag(folder, uid, Flag.X_SEND_IN_PROGRESS, true)

        send(outbox, queued.id)
        assertThat(delivered()).hasSize(0)
        assertThat(outbox.find(account.id, queued.id)?.state).isEqualTo(OutgoingState.UNCERTAIN)

        assertFailure { send(outbox, queued.id, retry = true, acknowledge = false) }
        assertThat(delivered()).hasSize(0)

        send(outbox, queued.id, retry = true, acknowledge = true)
        assertThat(delivered()).hasSize(1)
        assertThat(outbox.list(account.id)).isEmpty()
    }

    @Test
    fun `the old outbox is handed to Thunderbird's once, never sent by the hand-over and never duplicated`() {
        drafts.legacyRow(database, account, ResponseSeed(to = RECIPIENT, subject = "Queued", body = "One"))
        drafts.legacyRow(
            database,
            account,
            ResponseSeed(to = RECIPIENT, subject = "Risky", body = "Two"),
            OutgoingState.UNCERTAIN,
            uncertainAttempt = true,
        )
        val keptDraft = drafts.create(account.id, ResponseSeed(to = RECIPIENT, subject = "Still a draft"))

        val (_, outbox) = ready()
        val items = outbox.list(account.id)
        assertThat(items.map { it.subject }.toSet()).isEqualTo(setOf("Queued", "Risky"))
        assertThat(items.single { it.subject == "Queued" }.state).isEqualTo(OutgoingState.QUEUED)
        assertThat(items.single { it.subject == "Risky" }.state).isEqualTo(OutgoingState.UNCERTAIN)
        // Nothing was sent by the hand-over; the old table keeps only the draft.
        assertThat(delivered()).hasSize(0)
        assertThat(drafts.list(account.id).map { it.id }).isEqualTo(listOf(keptDraft.id))

        // Asking again, even through a fresh engine, hands over nothing more.
        assertThat(outbox.list(account.id)).hasSize(2)
        val (_, again) = ready()
        assertThat(again.list(account.id)).hasSize(2)

        // Sending delivers the queued message once and leaves the uncertain one for the user.
        send(again, items.single { it.subject == "Queued" }.id)
        assertThat(delivered()).isEqualTo(listOf("Queued"))
        assertThat(again.list(account.id).map { it.subject }).isEqualTo(listOf("Risky"))
    }

    @Test
    fun `a saved draft is filed in the Drafts folder, replaced on the next save, uploaded and removed on queueing`() {
        withOracleStore {
            it.getFolder("Drafts").takeUnless { f -> f.exists() }?.create(jakarta.mail.Folder.HOLDS_MESSAGES)
        }
        val (shared, outbox) = ready()
        MailFolderRoleStore(database, stores).seed(account, MailFolderRole.DRAFTS, "Drafts")
        assertThat(shared.hasDraftsFolder(account.id)).isEqualTo(true)
        val draft = drafts.create(account.id, ResponseSeed(to = RECIPIENT, subject = "Plan", body = "First"))

        assertThat(outbox.saveDraftCopy(account, draft.id, null)).isEqualTo(true)
        assertThat(localDrafts()).isEqualTo(1)
        drafts.save(account.id, draft.id, RECIPIENT, "Plan", "Second")
        assertThat(outbox.saveDraftCopy(account, draft.id, null)).isEqualTo(true)
        assertThat(localDrafts()).isEqualTo(1)
        // The row is still the edit buffer and nothing was sent.
        assertThat(delivered()).hasSize(0)

        assertThat(remoteDrafts()).isEqualTo(listOf("Plan"))

        // A draft with no recipient yet is stored too; queueing removes the copy and keeps the strict checks.
        val bare = drafts.create(account.id, ResponseSeed(subject = "Bare", body = "Text"))
        assertThat(outbox.saveDraftCopy(account, bare.id, null)).isEqualTo(true)
        assertThat(localDrafts()).isEqualTo(2)
        outbox.queue(account, draft.id, null)
        assertThat(localDrafts()).isEqualTo(1)
        assertThat(remoteDrafts()).isEqualTo(listOf("Bare"))
    }

    @Test
    fun `two offline saves leave one draft on the server once the phone is back online`() {
        withOracleStore {
            it.getFolder("Drafts").takeUnless { f -> f.exists() }?.create(jakarta.mail.Folder.HOLDS_MESSAGES)
        }
        val (shared, outbox) = ready()
        MailFolderRoleStore(database, stores).seed(account, MailFolderRole.DRAFTS, "Drafts")
        val draft = drafts.create(account.id, ResponseSeed(to = RECIPIENT, subject = "Plan", body = "First"))

        offline = true
        assertThat(outbox.saveDraftCopy(account, draft.id, null)).isEqualTo(true)
        drafts.save(account.id, draft.id, RECIPIENT, "Plan", "Second")
        assertThat(outbox.saveDraftCopy(account, draft.id, null)).isEqualTo(true)
        assertThat(localDrafts()).isEqualTo(1)
        offline = false
        shared.begin(account.id).use { it.flush() }

        assertThat(remoteDrafts()).isEqualTo(listOf("Plan"))
        assertThat(localDrafts()).isEqualTo(1)
        assertThat(shared.pendingCount(account.id)).isEqualTo(0)
    }

    @Test
    fun `a draft only the Drafts folder holds reopens whole and a save replaces it`() {
        withOracleStore {
            it.getFolder("Drafts").takeUnless { f -> f.exists() }?.create(jakarta.mail.Folder.HOLDS_MESSAGES)
        }
        val (shared, outbox) = ready()
        MailFolderRoleStore(database, stores).seed(account, MailFolderRole.DRAFTS, "Drafts")
        val identityStore = UtIdentityStore(database)
        val alternate = StoredIdentity("alt", Identity(name = "Alt Name", email = "alt@example.invalid"))
        identityStore.save(account, identityStore.list(account) + alternate)
        val draft = drafts.create(
            account.id,
            ResponseSeed(
                to = RECIPIENT,
                cc = "copy@example.invalid",
                bcc = "blind@example.invalid",
                subject = "Plan",
                body = "First",
            ),
        )
        drafts.setReadReceipt(draft.id, true)
        assertThat(outbox.saveDraftCopy(account, draft.id, alternate.identity)).isEqualTo(true)
        // As if another client had saved it: no edit buffer and no link here.
        drafts.delete(account.id, draft.id)
        database.execute("DELETE FROM draft_mirror")
        val folderId = checkNotNull(stores.get(account.id).getFolderId("Drafts"))
        val uid = stores.get(account.id).getMessageServerIds(folderId).single()

        val factory = ResponseDraftFactory(database, stores)
        val (reopened, messageId) = factory.openDraft(account.id, "Drafts", uid) { null }

        val buffer = drafts.get(account.id, reopened)
        assertThat(buffer.recipients).isEqualTo(RECIPIENT)
        assertThat(buffer.cc).isEqualTo("copy@example.invalid")
        assertThat(buffer.bcc).isEqualTo("blind@example.invalid")
        assertThat(buffer.subject).isEqualTo("Plan")
        assertThat(buffer.body).isEqualTo("First")
        assertThat(identityStore.forDraft(account, reopened).id).isEqualTo("alt")
        // Opening it again finds the buffer instead of making a second one.
        assertThat(factory.openDraft(account.id, "Drafts", uid) { reopened }.first).isEqualTo(reopened)
        // The receipt request saved in the draft's header comes back as the composer option.
        assertThat(drafts.readReceipt(reopened)).isEqualTo(true)
        // Edit as new reopens the same message as a second, unlinked buffer, leaving the first alone.
        val copy = factory.editAsNew(account.id, "Drafts", uid)
        assertThat(copy == reopened).isEqualTo(false)
        assertThat(drafts.get(account.id, copy).subject).isEqualTo("Plan")
        assertThat(drafts.get(account.id, copy).body).isEqualTo("First")
        assertThat(drafts.readReceipt(copy)).isEqualTo(true)
        drafts.delete(account.id, copy)

        ComposerDraftMirror(database, shared).link(account.id, reopened, messageId)
        drafts.save(account.id, reopened, RECIPIENT, "Plan", "Edited")
        assertThat(outbox.saveDraftCopy(account, reopened, alternate.identity)).isEqualTo(true)

        assertThat(localDrafts()).isEqualTo(1)
        assertThat(remoteDrafts()).isEqualTo(listOf("Plan"))
    }

    @Test
    fun `a Drafts-only draft with an attachment and an HTML part reopens with both and sends them back unchanged`() {
        withOracleStore {
            it.getFolder("Drafts").takeUnless { f -> f.exists() }?.create(jakarta.mail.Folder.HOLDS_MESSAGES)
        }
        val (shared, outbox) = ready()
        MailFolderRoleStore(database, stores).seed(account, MailFolderRole.DRAFTS, "Drafts")
        val identity = UtIdentityStore(database).list(account).first().identity
        val file = ByteArray(5000) { (it * 31).toByte() }
        val html = "<div>Formatted <b>draft</b></div>"
        val draft = drafts.create(account.id, ResponseSeed(to = RECIPIENT, subject = "Plan", body = "Formatted draft"))
        drafts.attach(account.id, draft.id, "plan.bin", "application/x-plan", file)
        OutgoingDraftExtras(database).put(
            draft.id,
            DraftExtras(html = html, textAtOpen = "Formatted draft", quoteStyle = QuoteStyle.HEADER),
        )
        assertThat(outbox.saveDraftCopy(account, draft.id, identity)).isEqualTo(true)
        // As if another client had saved it: no edit buffer and no link here.
        drafts.delete(account.id, draft.id)
        database.execute("DELETE FROM draft_mirror")
        val folderId = checkNotNull(stores.get(account.id).getFolderId("Drafts"))
        val uid = stores.get(account.id).getMessageServerIds(folderId).single()

        val (buffer, messageId) = ResponseDraftFactory(database, stores).openDraft(account.id, "Drafts", uid) { null }

        assertThat(drafts.get(account.id, buffer).body).isEqualTo("Formatted draft")
        val restored = drafts.attachments(account.id, buffer).single()
        assertThat(restored.name).isEqualTo("plan.bin")
        assertThat(restored.mimeType).isEqualTo("application/x-plan")
        val extras = checkNotNull(OutgoingDraftExtras(database).get(buffer))
        assertThat(extras.html).isEqualTo(html)
        assertThat(extras.quoteStyle).isEqualTo(QuoteStyle.HEADER)

        // The next save writes the same file and the same HTML, and the header still carries the quote style.
        ComposerDraftMirror(database, shared).link(account.id, buffer, messageId)
        val again = drafts.buildDraft(account, buffer, identity)
        val sent = drafts.build(account, buffer, identity)
        listOf(again, sent).forEach { message ->
            val bytes = java.io.ByteArrayOutputStream().also { message.writeTo(it) }.toByteArray()
            val parsed = com.fsck.k9.mail.internet.MimeMessage.parseMimeMessage(bytes.inputStream(), true, logger)
            val content = DraftContentReader(engineMessageExtractor, logger).read(parsed)
            assertThat(content.html).isEqualTo(html)
            assertThat(content.text).isEqualTo("Formatted draft")
            assertThat(content.attachments.single().bytes.toList()).isEqualTo(file.toList())
            assertThat(content.attachments.single().name).isEqualTo("plan.bin")
        }
        val header = DraftIdentityHeader.parse(
            again.getHeader(com.fsck.k9.mail.K9MailLib.IDENTITY_HEADER).firstOrNull(),
            logger,
        )
        assertThat(header.messageFormat).isEqualTo(DraftMessageFormat.HTML)
        assertThat(header.quoteStyle).isEqualTo(QuoteStyle.HEADER)

        // Once the text is edited the old HTML would be stale, so the draft goes back as plain text.
        drafts.save(account.id, buffer, RECIPIENT, "Plan", "Edited")
        val edited = drafts.buildDraft(account, buffer, identity)
        val editedBytes = java.io.ByteArrayOutputStream().also { edited.writeTo(it) }.toByteArray()
        val editedContent = DraftContentReader(engineMessageExtractor, logger)
            .read(com.fsck.k9.mail.internet.MimeMessage.parseMimeMessage(editedBytes.inputStream(), true, logger))
        assertThat(editedContent.html).isEqualTo(null)
        assertThat(editedContent.attachments.single().bytes.toList()).isEqualTo(file.toList())
    }

    @Test
    fun `an account with no Drafts folder keeps the draft on the phone only`() {
        val (shared, outbox) = ready()
        assertThat(shared.hasDraftsFolder(account.id)).isEqualTo(false)
        val draft = drafts.create(account.id, ResponseSeed(to = RECIPIENT, subject = "Plan", body = "First"))
        assertThat(outbox.saveDraftCopy(account, draft.id, null)).isEqualTo(false)
    }

    @Test
    fun `To Cc and Bcc each receive the message without exposing the blind recipient`() {
        server.setUser("copy@example.invalid", "copy", PASSWORD)
        server.setUser("blind@example.invalid", "blind", PASSWORD)
        server.purgeEmailFromAllMailboxes()
        val (_, outbox) = ready()
        val draft = drafts.create(
            account.id,
            ResponseSeed(to = RECIPIENT, subject = "Recipient privacy", body = "Body"),
        )
        drafts.save(
            account.id,
            draft.id,
            RECIPIENT,
            "Recipient privacy",
            "Private fixture body",
            cc = "Copy <copy@example.invalid>",
            bcc = "Blind <blind@example.invalid>",
        )
        val queued = outbox.queue(account, draft.id, null)
        send(outbox, queued.id)
        for (address in listOf(RECIPIENT, "copy@example.invalid", "blind@example.invalid")) {
            val message = inboxOf(address).single()
            assertThat(message.subject).isEqualTo("Recipient privacy")
            assertThat(message.getHeader("Bcc")).isEqualTo(null)
            assertThat(message.getHeader("To").single()).isEqualTo(RECIPIENT)
            assertThat(message.getHeader("Cc").single()).isEqualTo("Copy <copy@example.invalid>")
            assertThat(message.allHeaders.toList().any { "blind@example.invalid" in it.value }).isEqualTo(false)
        }
    }

    @Test
    fun `attachments arrive with their name, type and bytes`() {
        val (_, outbox) = ready()
        val draft = drafts.create(account.id, ResponseSeed(to = RECIPIENT, subject = "With attachment", body = "See"))
        val bytes = ByteArray(5000) { (it * 31).toByte() }
        drafts.attach(account.id, draft.id, "report.pdf", "application/pdf", bytes)
        drafts.attach(account.id, draft.id, "notes.txt", "text/plain", "hello".toByteArray())
        send(outbox, outbox.queue(account, draft.id, null).id)
        val content = inboxOf(RECIPIENT).single().content as jakarta.mail.Multipart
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

    @Test
    fun `a reply keeps its threading and quoted body, and the Sent copy keeps Bcc`() {
        server.setUser("blind@example.invalid", "blind", PASSWORD)
        server.purgeEmailFromAllMailboxes()
        val (_, outbox) = ready()
        val draft = drafts.create(
            account.id,
            ResponseSeed(
                to = RECIPIENT,
                subject = "Re: Response fixture",
                body = "\n\n> Body λ",
                inReplyTo = "<response-parent@example.invalid>",
                references = "<response-root@example.invalid> <response-parent@example.invalid>",
            ),
        )
        drafts.save(
            account.id,
            draft.id,
            RECIPIENT,
            draft.subject,
            "Answer λ\n\n> Body λ",
            bcc = "blind@example.invalid",
        )
        val queued = outbox.queue(account, draft.id, null)
        send(outbox, queued.id)
        val received = inboxOf(RECIPIENT).single()
        assertThat(received.subject).isEqualTo("Re: Response fixture")
        assertThat(received.getHeader("In-Reply-To").single()).isEqualTo("<response-parent@example.invalid>")
        assertThat(received.getHeader("References").single())
            .isEqualTo("<response-root@example.invalid> <response-parent@example.invalid>")
        assertThat(received.content.toString().contains("> Body λ")).isEqualTo(true)
        assertThat(received.getHeader("Bcc")).isEqualTo(null)
        withOracleStore { store ->
            val folder = store.getFolder("Sent")
            folder.open(jakarta.mail.Folder.READ_ONLY)
            val saved = folder.messages.single()
            assertThat(saved.getHeader("Bcc").single()).isEqualTo("blind@example.invalid")
            assertThat(saved.getHeader("In-Reply-To").single()).isEqualTo("<response-parent@example.invalid>")
            folder.close(false)
        }
    }

    @Test
    fun `a message from the chosen identity carries its From, Reply-To and signature`() {
        val (_, outbox) = ready()
        val identities = UtIdentityStore(database)
        val work = StoredIdentity(
            "work",
            Identity("Work", "Work Name", "work@example.invalid", "Work sig", true, false, "reply@example.invalid"),
        )
        identities.save(account, listOf(identities.list(account).single(), work))
        val draft = drafts.create(
            account.id,
            ResponseSeed(to = RECIPIENT, subject = "Identity fixture", body = "Hello λ"),
        )
        identities.pick(draft.id, work)
        val queued = outbox.queue(account, draft.id, identities.forDraft(account, draft.id).identity)
        send(outbox, queued.id)
        val received = inboxOf(RECIPIENT).single()
        assertThat(received.from.single().toString()).isEqualTo("Work Name <work@example.invalid>")
        assertThat((received.replyTo.single() as jakarta.mail.internet.InternetAddress).address)
            .isEqualTo("reply@example.invalid")
        assertThat(received.content.toString().lines().joinToString("\n") { it.trimEnd() })
            .isEqualTo("Hello λ\n\n--\nWork sig")
    }

    private fun inboxOf(address: String): List<jakarta.mail.internet.MimeMessage> {
        val user = server.managers.userManager.getUserByEmail(address)
        return server.managers.imapHostManager.getInbox(user).messages.map { it.mimeMessage }
    }

    private fun localDrafts(): Int {
        val folder = checkNotNull(stores.get(account.id).getFolderId("Drafts"))
        return stores.get(account.id).getMessageCount(folder)
    }

    private fun remoteDrafts(): List<String> {
        var subjects = emptyList<String>()
        withOracleStore { store ->
            val folder = store.getFolder("Drafts")
            folder.open(jakarta.mail.Folder.READ_ONLY)
            subjects = folder.messages.filterNot { it.isSet(jakarta.mail.Flags.Flag.DELETED) }.map { it.subject }
            folder.close(false)
        }
        return subjects
    }

    /** What reached the recipient (not the Sent copy filed in the sender's own mailbox). */
    private fun delivered(): List<String> {
        val user = server.managers.userManager.getUserByEmail(RECIPIENT)
        return server.managers.imapHostManager.getInbox(user).messages.map { it.mimeMessage.subject }
    }

    private fun sentCopies(): Int {
        var count = 0
        withOracleStore { store ->
            val folder = store.getFolder("Sent")
            folder.open(jakarta.mail.Folder.READ_ONLY)
            count = folder.messageCount
            folder.close(false)
        }
        return count
    }

    private fun withOracleStore(block: (jakarta.mail.Store) -> Unit) {
        val context = javax.net.ssl.SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(systemTrustManager(trustedCertificates)), null)
        }
        val properties = Properties().apply {
            put("mail.imaps.ssl.socketFactory", context.socketFactory)
            put("mail.imaps.ssl.checkserveridentity", "true")
        }
        JakartaSession.getInstance(properties).getStore("imaps").use { store ->
            store.connect("localhost", server.imaps.port, "fixture", PASSWORD)
            block(store)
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
    }
}
