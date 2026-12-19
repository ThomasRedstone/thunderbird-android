package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isTrue
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.internet.MimeUtility
import java.util.UUID
import net.thunderbird.app.ubuntutouch.settings.UtPrivacySettings
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OutgoingMailStoreTest {
    @get:Rule val directory = TemporaryFolder()
    private var previousMimeDirectory: java.io.File? = null

    @Before
    fun prepareMimeDirectory() {
        previousMimeDirectory = BinaryTempFileBody.getTempDirectory()
        BinaryTempFileBody.setTempDirectory(directory.newFolder("mime"))
    }

    private val registry = StoreFixtureRegistry { directory.root }

    private fun seeds(database: MailDatabase): StoreTestFixtures = registry.of(database)

    @After
    fun restoreMimeDirectory() {
        registry.close()
        BinaryTempFileBody.setTempDirectory(previousMimeDirectory)
    }

    @Test
    fun `draft survives restart and builds with a stable message id and UTF8 body`() {
        val path = directory.root.toPath().resolve("mail.sqlite")
        var draftId = ""
        val accountId = MailDatabase(path).use { database ->
            val account = account(database)
            val testSubject = OutgoingMailStore(database)
            val draft = testSubject.create(account.id)
            draftId = draft.id
            testSubject.save(account.id, draft.id, "recipient@example.invalid", "Ünicode", "Hello λ\n.A dot")
            account.id
        }
        MailDatabase(path).use { database ->
            val account = UtAccountManager(
                AccountSettingsStorage(database),
                FakeCredentialStore(),
            ).findById(accountId)!!
            val testSubject = OutgoingMailStore(database)
            val restored = testSubject.get(accountId, draftId)
            assertThat(restored.state).isEqualTo(OutgoingState.DRAFT)
            val message = testSubject.build(account, draftId)
            assertThat(message.subject).isEqualTo("Ünicode")
            assertThat(message.messageId).isNotNull()
            val part = MimeUtility.findFirstPartByMimeType(message, "text/plain")
            assertThat(engineMessageExtractor.getTextFromPart(part).replace("\r\n", "\n")).isEqualTo("Hello λ\n.A dot")
            // Building leaves the draft in place until the Outbox has taken the message.
            assertThat(testSubject.get(accountId, draftId).state).isEqualTo(OutgoingState.DRAFT)
        }
    }

    @Test
    fun `account removal cascades drafts and legacy rows`() {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val account = account(database)
            val store = OutgoingMailStore(database)
            val draft = store.legacyRow(database, account)
            val other = account(database)
            assertThat(store.list(other.id)).isEqualTo(emptyList())
            assertThat(runCatching { store.get(other.id, draft.id) }.isFailure).isTrue()
            database.execute("DELETE FROM accounts WHERE id=?", account.id.toString())
            assertThat(store.list(account.id)).isEqualTo(emptyList())
        }
    }

    @Test
    fun `header injection is rejected without overwriting the previous draft`() {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val account = account(database)
            val testSubject = OutgoingMailStore(database)
            val draft = testSubject.create(account.id)
            testSubject.save(account.id, draft.id, "recipient@example.invalid", "Safe", "Body")
            assertThat(
                runCatching {
                    testSubject.save(
                        account.id,
                        draft.id,
                        "recipient@example.invalid\r\nBcc: attacker@example.invalid",
                        "",
                        "",
                    )
                }.isFailure,
            ).isTrue()
            assertThat(testSubject.get(account.id, draft.id).subject).isEqualTo("Safe")
        }
    }

    @Test
    fun `schema three upgrade preserves accounts secrets index and creates empty outbox`() {
        val path = directory.root.toPath().resolve("mail.sqlite")
        val accountId = MailDatabase(path).use { database ->
            val account = account(database)
            database.execute("INSERT INTO signon_identity_index(key,identity_id) VALUES('fixture',42)")
            database.execute("DROP TABLE outgoing")
            if ("in_reply_to" in database.query("PRAGMA table_info(outgoing)") { getText(1) }) {
                database.execute("ALTER TABLE outgoing DROP COLUMN in_reply_to")
                database.execute("ALTER TABLE outgoing DROP COLUMN thread_references")
            }
            database.execute("DROP TABLE pending_flags")
            database.execute("DROP TABLE sent_copies")
            database.execute("DROP TABLE sent_settings")
            database.execute("ALTER TABLE accounts DROP COLUMN oauth_provider")
            database.execute("PRAGMA user_version=3")
            account.id
        }
        MailDatabase(path).use { database ->
            assertThat(OutgoingMailStore(database).list(accountId)).isEqualTo(emptyList())
            assertThat(SignonIdentityIndex(database).find("fixture")).isEqualTo(42L)
            assertThat(AccountSettingsStorage(database).all().single().id).isEqualTo(accountId)
            assertThat(database.query("PRAGMA user_version") { getLong(0) }.single()).isEqualTo(22L)
        }
    }

    @Test
    fun `schema four pending rows retain MIME and require review because old attempt history is unavailable`() {
        val path = directory.root.toPath().resolve("mail.sqlite")
        val reference = MailDatabase(path).use { database ->
            val account = account(database)
            val store = OutgoingMailStore(database)
            val draft = store.legacyRow(database, account)
            database.execute("ALTER TABLE outgoing DROP COLUMN cc")
            database.execute("ALTER TABLE outgoing DROP COLUMN bcc")
            database.execute("ALTER TABLE outgoing DROP COLUMN uncertain_attempt")
            if ("in_reply_to" in database.query("PRAGMA table_info(outgoing)") { getText(1) }) {
                database.execute("ALTER TABLE outgoing DROP COLUMN in_reply_to")
                database.execute("ALTER TABLE outgoing DROP COLUMN thread_references")
            }
            database.execute("DROP TABLE pending_flags")
            database.execute("DROP TABLE sent_copies")
            database.execute("DROP TABLE sent_settings")
            database.execute("ALTER TABLE accounts DROP COLUMN oauth_provider")
            database.execute("PRAGMA user_version=4")
            account.id to draft.id
        }
        MailDatabase(path).use { database ->
            val store = OutgoingMailStore(database)
            val (account, id) = reference
            assertThat(store.get(account, id).hasUncertainAttempt).isTrue()
            val handOver = store.handOverCandidates(account).single()
            assertThat(handOver.id).isEqualTo(id)
            assertThat(handOver.risky).isTrue()
            assertThat(handOver.mime.isNotEmpty()).isTrue()
        }
    }

    @Test
    fun `recipient fields survive restart and Bcc-only drafts can build`() {
        val path = directory.root.toPath().resolve("recipients.sqlite")
        val reference = MailDatabase(path).use { database ->
            val account = account(database)
            val testSubject = OutgoingMailStore(database)
            val draft = testSubject.create(account.id)
            testSubject.save(account.id, draft.id, "", "Blind only", "Body λ", bcc = "Blind <blind@example.invalid>")
            account.id to draft.id
        }
        MailDatabase(path).use { database ->
            val (accountId, id) = reference
            val account = UtAccountManager(
                AccountSettingsStorage(database),
                FakeCredentialStore(),
            ).findById(accountId)!!
            val testSubject = OutgoingMailStore(database)
            assertThat(testSubject.get(accountId, id).bcc).isEqualTo("Blind <blind@example.invalid>")
            val mime = testSubject.build(account, id)
            assertThat(mime.getHeader("Bcc").single()).isEqualTo("Blind <blind@example.invalid>")
            assertThat(mime.getHeader("To").isEmpty()).isTrue()
        }
    }

    @Test
    fun `a read receipt choice adds the Disposition-Notification-To headers and survives restart`() {
        val path = directory.root.toPath().resolve("receipt.sqlite")
        val reference = MailDatabase(path).use { database ->
            val account = account(database)
            val testSubject = OutgoingMailStore(database)
            val draft = testSubject.create(account.id)
            testSubject.save(account.id, draft.id, "to@example.invalid", "Receipt", "Body")
            testSubject.setReadReceipt(draft.id, true)
            account.id to draft.id
        }
        MailDatabase(path).use { database ->
            val (accountId, id) = reference
            val account = UtAccountManager(
                AccountSettingsStorage(database),
                FakeCredentialStore(),
            ).findById(accountId)!!
            val testSubject = OutgoingMailStore(database)
            assertThat(testSubject.readReceipt(id)).isTrue()
            val asked = testSubject.build(account, id)
            assertThat(asked.getHeader("Disposition-Notification-To").size).isEqualTo(1)
            assertThat(testSubject.buildDraft(account, id).getHeader("Disposition-Notification-To").size).isEqualTo(1)
            testSubject.setReadReceipt(id, false)
            assertThat(testSubject.readReceipt(id)).isFalse()
            assertThat(testSubject.build(account, id).getHeader("Disposition-Notification-To").isEmpty()).isTrue()
        }
    }

    @Test
    fun `schema five upgrade preserves frozen MIME and uncertainty with empty added recipients`() {
        val path = directory.root.toPath().resolve("upgrade.sqlite")
        val reference = MailDatabase(path).use { database ->
            val account = account(database)
            val store = OutgoingMailStore(database)
            val draft = store.legacyRow(database, account, uncertainAttempt = true)
            val mime = database.query("SELECT mime FROM outgoing WHERE id=?", draft.id) { getBlob(0) }.single()
            database.execute("ALTER TABLE outgoing DROP COLUMN cc")
            database.execute("ALTER TABLE outgoing DROP COLUMN bcc")
            if ("in_reply_to" in database.query("PRAGMA table_info(outgoing)") { getText(1) }) {
                database.execute("ALTER TABLE outgoing DROP COLUMN in_reply_to")
                database.execute("ALTER TABLE outgoing DROP COLUMN thread_references")
            }
            database.execute("DROP TABLE pending_flags")
            database.execute("DROP TABLE sent_copies")
            database.execute("DROP TABLE sent_settings")
            database.execute("ALTER TABLE accounts DROP COLUMN oauth_provider")
            database.execute("PRAGMA user_version=5")
            Triple(account.id, draft.id, mime)
        }
        MailDatabase(path).use { database ->
            val testSubject = OutgoingMailStore(database)
            val (account, id, mime) = reference
            val restored = testSubject.get(account, id)
            assertThat(restored.cc).isEqualTo("")
            assertThat(restored.bcc).isEqualTo("")
            assertThat(restored.hasUncertainAttempt).isTrue()
            assertThat(restored.state).isEqualTo(OutgoingState.QUEUED)
            val handOver = testSubject.handOverCandidates(account).single()
            assertThat(handOver.risky).isTrue()
            assertThat(handOver.mime.contentEquals(mime)).isTrue()
        }
    }

    @Test
    fun `Cc and Bcc reject injected headers and invalid recipients without building`() {
        MailDatabase(directory.root.toPath().resolve("invalid.sqlite")).use { database ->
            val account = account(database)
            val testSubject = OutgoingMailStore(database)
            val draft = testSubject.create(account.id)
            for (blind in listOf(false, true)) {
                val injected = "copy@example.invalid\r\nInjected: yes"
                assertThat(
                    runCatching {
                        testSubject.save(
                            account.id,
                            draft.id,
                            "",
                            "Subject",
                            "Body",
                            cc = if (blind) "" else injected,
                            bcc = if (blind) injected else "",
                        )
                    }.isFailure,
                ).isTrue()
                testSubject.save(
                    account.id,
                    draft.id,
                    "",
                    "Subject",
                    "Body",
                    cc = if (blind) "" else "invalid",
                    bcc = if (blind) "invalid" else "",
                )
                assertThat(runCatching { testSubject.build(account, draft.id) }.isFailure).isTrue()
                assertThat(testSubject.get(account.id, draft.id).state).isEqualTo(OutgoingState.DRAFT)
            }
        }
    }

    @Test
    fun `schema six upgrade preserves recipients and queued MIME without inventing uncertain history`() {
        val path = directory.root.toPath().resolve("version-six.sqlite")
        val reference = MailDatabase(path).use { database ->
            val account = account(database)
            val store = OutgoingMailStore(database)
            val draft = store.create(account.id)
            store.save(
                account.id,
                draft.id,
                "recipient@example.invalid",
                "Migration",
                "Body",
                cc = "copy@example.invalid",
                bcc = "blind@example.invalid",
            )
            store.legacyFreeze(database, account, draft.id)
            if ("in_reply_to" in database.query("PRAGMA table_info(outgoing)") { getText(1) }) {
                database.execute("ALTER TABLE outgoing DROP COLUMN in_reply_to")
                database.execute("ALTER TABLE outgoing DROP COLUMN thread_references")
            }
            database.execute("DROP TABLE pending_flags")
            database.execute("DROP TABLE sent_copies")
            database.execute("DROP TABLE sent_settings")
            database.execute("ALTER TABLE accounts DROP COLUMN oauth_provider")
            database.execute("PRAGMA user_version=6")
            account.id to draft.id
        }
        MailDatabase(path).use { database ->
            val (account, id) = reference
            val testSubject = OutgoingMailStore(database)
            assertThat(testSubject.get(account, id).cc).isEqualTo("copy@example.invalid")
            assertThat(testSubject.get(account, id).bcc).isEqualTo("blind@example.invalid")
            assertThat(testSubject.get(account, id).hasUncertainAttempt).isFalse()
            assertThat(testSubject.handOverCandidates(account).single().id).isEqualTo(id)
            assertThat(database.query("SELECT COUNT(*) FROM pending_flags") { getLong(0) }.single()).isEqualTo(0L)
        }
    }

    @Test
    fun `schema seven upgrade preserves pending flags and frozen outgoing data`() {
        val path = directory.root.toPath().resolve("version-seven.sqlite")
        val reference = MailDatabase(path).use { database ->
            val account = account(database)
            val store = OutgoingMailStore(database)
            val draft = store.legacyRow(database, account)
            database.createOldCacheTables()
            database.execute("DROP TABLE pending_flags")
            database.execute(
                "CREATE TABLE pending_flags (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "account TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE, " +
                    "folder INTEGER NOT NULL REFERENCES folders(id) ON DELETE CASCADE, uid TEXT NOT NULL, " +
                    "flag TEXT NOT NULL, enabled INTEGER NOT NULL, uid_validity INTEGER NOT NULL, " +
                    "UNIQUE(account,folder,uid,flag))",
            )
            database.execute(
                "INSERT INTO folders(account,server_id,name,type) VALUES(?,'INBOX','Inbox','INBOX')",
                account.id.toString(),
            )
            val folder = database.query("SELECT id FROM folders") { getLong(0) }.single()
            database.execute(
                "INSERT INTO pending_flags(account,folder,uid,flag,enabled,uid_validity) " +
                    "VALUES(?,?,'1','SEEN',1,42)",
                account.id.toString(),
                folder,
            )
            database.execute("ALTER TABLE outgoing DROP COLUMN in_reply_to")
            database.execute("ALTER TABLE outgoing DROP COLUMN thread_references")
            database.execute("DROP TABLE sent_copies")
            database.execute("DROP TABLE sent_settings")
            database.execute("ALTER TABLE accounts DROP COLUMN oauth_provider")
            database.execute("PRAGMA user_version=7")
            account.id to draft.id
        }
        MailDatabase(path).use { database ->
            val (account, id) = reference
            val testSubject = OutgoingMailStore(database)
            assertThat(testSubject.get(account, id).inReplyTo).isEqualTo("")
            assertThat(testSubject.get(account, id).references).isEqualTo("")
            assertThat(testSubject.handOverCandidates(account).single().id).isEqualTo(id)
            val pending = database.query(
                "SELECT uid_validity, folder FROM pending_flags",
            ) { getLong(0) to getText(1) }.single()
            assertThat(pending.first).isEqualTo(42L)
            assertThat(pending.second).isEqualTo("INBOX")
        }
    }

    @Test
    fun `schema eight upgrade keeps threading frozen MIME and creates independent Sent state`() {
        val path = directory.root.toPath().resolve("version-eight.sqlite")
        val reference = MailDatabase(path).use { database ->
            val account = account(database)
            val store = OutgoingMailStore(database)
            val draft = store.create(
                account.id,
                ResponseSeed(
                    to = "recipient@example.invalid",
                    body = "Body",
                    inReplyTo = "<parent@example.invalid>",
                    references = "<parent@example.invalid>",
                ),
            )
            store.legacyFreeze(database, account, draft.id)
            val raw = database.query("SELECT mime FROM outgoing WHERE id=?", draft.id) { getBlob(0) }.single()
            database.execute("DROP TABLE sent_copies")
            database.execute("DROP TABLE sent_settings")
            database.execute("ALTER TABLE accounts DROP COLUMN oauth_provider")
            database.execute("PRAGMA user_version=8")
            Triple(account.id, draft.id, raw)
        }
        MailDatabase(path).use { database ->
            val (account, id, raw) = reference
            val testSubject = OutgoingMailStore(database)
            assertThat(testSubject.get(account, id).inReplyTo).isEqualTo("<parent@example.invalid>")
            assertThat(testSubject.handOverCandidates(account).single().mime.contentEquals(raw)).isTrue()
            assertThat(database.query("SELECT COUNT(*) FROM sent_copies") { getLong(0) }.single()).isEqualTo(0L)
        }
    }

    @Test
    fun `privacy settings drop the User-Agent and write the date in UTC`() {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val account = account(database)
            fun built(privacy: UtPrivacySettings): com.fsck.k9.mail.internet.MimeMessage {
                val store = OutgoingMailStore(database) { privacy }
                val draft = store.create(account.id)
                store.save(account.id, draft.id, "recipient@example.invalid", "Hi", "Body")
                return store.build(account, draft.id)
            }

            val open = built(UtPrivacySettings())
            val hidden = built(UtPrivacySettings(hideUserAgent = true, hideTimeZone = true))

            assertThat(open.getHeader("User-Agent").single()).isEqualTo(OutgoingMailStore.USER_AGENT)
            assertThat(hidden.getHeader("User-Agent").toList()).isEqualTo(emptyList())
            assertThat(hidden.getHeader("Date").single().endsWith("+0000")).isTrue()
        }
    }

    private fun account(database: MailDatabase): UtMailAccount {
        val server = ServerSettings(
            "imap",
            "localhost",
            993,
            ConnectionSecurity.SSL_TLS_REQUIRED,
            AuthType.PLAIN,
            "fixture",
            null,
            null,
        )
        return UtMailAccount(
            AccountIdFactory.create(),
            "Fixture",
            "fixture@example.invalid",
            server,
            server.copy(type = "smtp", port = 465),
            UUID.randomUUID().toString(),
        ).also { AccountSettingsStorage(database).insert(it) }
    }
}
