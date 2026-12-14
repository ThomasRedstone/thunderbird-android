package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mail.MessageDownloadState
import com.fsck.k9.mail.ServerSettings
import net.thunderbird.app.ubuntutouch.ui.messageIdentity
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MailMoveStoreTest {
    @get:Rule val directory = TemporaryFolder()
    private val registry = StoreFixtureRegistry { directory.root }

    @After
    fun closeStores() = registry.close()

    @Test
    fun `filing subject bounds headers and decodes folded unicode without parsing bodies`() = fixture {
            database,
            account,
            testSubject,
        ->
        val key = MailMessageKey(account, "INBOX", "1")
        seeds(database).saveMessage(account, "INBOX", "1", "Subject: Café\r\n continued\r\n\r\nBody")
        val queued = testSubject.enqueue(key, "Archive")
        assertThat(queued.subject).isEqualTo("Café continued")
        testSubject.cancelQueued(queued)
        seeds(database).saveMessage(account, "INBOX", "1", "Subject: " + "x".repeat(65536) + "\r\n\r\nBody")
        assertThat(testSubject.enqueue(key, "Archive").subject).isEqualTo(null)
    }

    @Test
    fun `schema sixteen history remains unknown rather than matching a reused source`() {
        val path = directory.root.toPath().resolve("legacy-identity.sqlite")
        lateinit var record: MailMove
        MailDatabase(path).use { database ->
            val account = populate(database)
            record =
                MailMoveStore(
                    database,
                    seeds(database).stores,
                ).enqueue(MailMessageKey(account, "INBOX", "1"), "Archive")
            database.execute("ALTER TABLE mail_moves DROP COLUMN message_subject")
            database.execute("ALTER TABLE mail_moves DROP COLUMN message_date")
            database.execute("PRAGMA user_version=16")
        }
        MailDatabase(path).use { database ->
            val recovered = MailMoveStore(database, seeds(database).stores).get(record.account, record.id)
            assertThat(recovered.subject).isEqualTo(null)
            assertThat(recovered.messageDate).isEqualTo(null)
            assertThat(recovered.messageIdentity()).isEqualTo("Message identity unavailable")
        }
    }

    @Test
    fun `filing identity survives source replacement and database reopen`() {
        val path = directory.root.toPath().resolve("identity.sqlite")
        lateinit var record: MailMove
        MailDatabase(path).use { database ->
            val account = populate(database)
            seeds(database).saveMessage(
                account,
                "INBOX",
                "1",
                "Subject: =?UTF-8?B?Q2Fmw6k=?=\r\nDate: Thu, 01 Jan 1970 00:00:42 +0000\r\n\r\nBody",
            )
            val date = checkNotNull(StoreMailReads(seeds(database).stores).effectiveDate(account, "INBOX", "1"))
            val testSubject = MailMoveStore(database, seeds(database).stores)
            record = testSubject.enqueue(MailMessageKey(account, "INBOX", "1"), "Archive")
            assertThat(record.messageDate).isEqualTo(date)
            assertThat(record.subject).isEqualTo("Café")
            seeds(database).folder(account, "INBOX").destroyMessages(listOf("1"))
        }
        MailDatabase(path).use { database ->
            val testSubject = MailMoveStore(database, seeds(database).stores)
            assertThat(testSubject.get(record.account, record.id)).isEqualTo(record)
            assertThat(record.toString()).isEqualTo("MailMove(redacted)")
        }
    }

    @Test
    fun `repeat copy review is scoped to the destination generation`() = fixture { database, account, store ->
        val key = MailMessageKey(account, "INBOX", "1")
        val first = store.enqueue(key, "Archive", MailMoveKind.COPY)
        store.finish(store.claim(first), confirmed = true)
        seeds(database).folder(account, "Archive").setFolderExtraNumber("imapUidValidity", 3)
        assertThat(store.enqueue(key, "Archive", MailMoveKind.COPY).targetValidity).isEqualTo(3L)
    }

    @Test
    fun `a verified new connection does not inherit a different connections completed move`() = fixture {
            database,
            account,
            store,
        ->
        val key = MailMessageKey(account, "INBOX", "1")
        store.finish(store.claim(store.enqueue(key, "Archive")), confirmed = true)
        val settings = AccountSettingsStorage(database)
        val original = settings.all().single()
        val changed = original.copy(incoming = original.incoming.copy(host = "changed.example.invalid"))
        settings.update(changed)
        val binding = mailCacheBinding(changed)
        MessageOriginStore(database).record(account, "INBOX", "1", binding)
        seeds(database).folder(account, "Archive").setFolderExtraString(CACHE_BINDING_KEY, binding)
        assertThat(store.enqueue(key, "Archive", MailMoveKind.COPY).binding).isEqualTo(binding)
    }

    @Test
    fun `completed copies require review for repeats and do not prevent a later move`() = fixture { _, account, store ->
        val key = MailMessageKey(account, "INBOX", "1")
        val first = store.enqueue(key, "Archive", MailMoveKind.COPY)
        assertThat(first.kind).isEqualTo(MailMoveKind.COPY)
        store.finish(store.claim(first), confirmed = true)
        assertThat(runCatching { store.enqueue(key, "Archive", MailMoveKind.COPY) }.isFailure).isTrue()
        val repeated = store.enqueue(key, "Archive", MailMoveKind.COPY, acknowledgeDuplicateRisk = true)
        assertThat(repeated.id == first.id).isEqualTo(false)
        store.cancelQueued(repeated)
        val move = store.enqueue(key, "Archive")
        assertThat(move.kind).isEqualTo(MailMoveKind.MOVE)
        store.finish(store.claim(move), confirmed = true)
        assertThat(
            runCatching {
                store.enqueue(key, "Archive", MailMoveKind.COPY, acknowledgeDuplicateRisk = true)
            }.isFailure,
        ).isTrue()
    }

    @Test
    fun `interrupted copy reopens with its kind and retained payload and cannot be queued around`() {
        val path = directory.root.toPath().resolve("copy.sqlite")
        lateinit var account: AccountId
        lateinit var id: String
        MailDatabase(path).use { database ->
            account = populate(database)
            val store = MailMoveStore(database, seeds(database).stores)
            id = store.claim(store.enqueue(MailMessageKey(account, "INBOX", "1"), "Archive", MailMoveKind.COPY)).id
        }
        MailDatabase(path).use { database ->
            val store = MailMoveStore(database, seeds(database).stores)
            val recovered = store.get(account, id)
            assertThat(recovered.kind).isEqualTo(MailMoveKind.COPY)
            assertThat(recovered.state).isEqualTo(MailMoveState.UNKNOWN)
            assertThat(recovered.uncertain).isTrue()
            assertThat(runCatching { store.claim(recovered) }.isFailure).isTrue()
            assertThat(
                runCatching {
                    store.enqueue(MailMessageKey(account, "INBOX", "1"), "Archive")
                }.isFailure,
            ).isTrue()
            assertThat(
                MailMovePayloadStore(database, seeds(database).stores).info(account, id)?.bytes,
            ).isEqualTo(rawSize(database, account))
        }
    }

    @Test
    fun `schema fifteen records migrate as moves without losing uncertain recovery bytes`() {
        val path = directory.root.toPath().resolve("legacy-copy.sqlite")
        lateinit var account: AccountId
        MailDatabase(path).use { database ->
            account = populate(database)
            val store = MailMoveStore(database, seeds(database).stores)
            store.claim(store.enqueue(MailMessageKey(account, "INBOX", "1"), "Archive"))
            database.execute("ALTER TABLE mail_moves DROP COLUMN kind")
            database.execute("PRAGMA user_version=15")
        }
        MailDatabase(path).use { database ->
            val recovered = MailMoveStore(database, seeds(database).stores).list(account).single()
            assertThat(recovered.kind).isEqualTo(MailMoveKind.MOVE)
            assertThat(recovered.state).isEqualTo(MailMoveState.UNKNOWN)
            assertThat(
                MailMovePayloadStore(database, seeds(database).stores).info(account, recovered.id)?.bytes,
            ).isEqualTo(rawSize(database, account))
            assertThat(database.query("PRAGMA user_version") { getLong(0) }.single()).isEqualTo(20L)
        }
    }

    @Test
    fun `retained binary bytes flags and completeness survive source folder removal and database reopen`() {
        val path = directory.root.toPath().resolve("mail.sqlite")
        lateinit var raw: ByteArray
        var date = 0L
        lateinit var account: AccountId
        lateinit var id: String
        MailDatabase(path).use { database ->
            account = populate(database)
            val seeded = seeds(database)
            seeded.saveMessage(
                account,
                "INBOX",
                "1",
                "Subject: Large\r\nDate: Thu, 01 Jan 1970 00:00:42 +0000\r\n\r\n" +
                    "b".repeat(SOURCE_PAGE_BYTES * 2 + 17),
            )
            seeded.folder(account, "INBOX").setMessageFlag("1", Flag.SEEN, true)
            val reads = StoreMailReads(seeded.stores)
            raw = checkNotNull(reads.raw(account, "INBOX", "1"))
            date = checkNotNull(reads.effectiveDate(account, "INBOX", "1"))
            val store = MailMoveStore(database, seeds(database).stores)
            val queued = store.enqueue(MailMessageKey(account, "INBOX", "1"), "Archive")
            id = queued.id
            store.finish(store.claim(queued), confirmed = true)
            seeded.storage(account).createFolderUpdater().use { it.deleteFolders(listOf("INBOX")) }
        }
        MailDatabase(path).use { database ->
            val testSubject = MailMovePayloadStore(database, seeds(database).stores)
            assertThat(testSubject.info(account, id)).isEqualTo(MailMovePayloadInfo(raw.size.toLong(), true, date))
            assertThat(testSubject.flags(account, id)).isEqualTo(setOf(Flag.X_DOWNLOADED_FULL, Flag.SEEN))
            var offset: Long? = 0
            val recovered = StringBuilder()
            while (offset != null) {
                val page = testSubject.page(account, id, offset)
                recovered.append(page.text)
                offset = page.nextOffset
            }
            assertThat(recovered.toString()).isEqualTo(escapedSourceBytes(raw))
            val foreign = AccountIdFactory.create()
            assertThat(testSubject.info(foreign, id)).isEqualTo(null)
            assertThat(runCatching { testSubject.page(foreign, id, 0) }.isFailure).isTrue()
            assertThat(runCatching { testSubject.page(account, id, Long.MAX_VALUE) }.isFailure).isTrue()
        }
    }

    @Test
    fun `payload release requires exact complete destination cache with original context and generation`() = fixture {
            database,
            account,
            store,
        ->
        val seeded = seeds(database)
        val target = seeded.folder(account, "Archive")
        val queued = store.enqueue(MailMessageKey(account, "INBOX", "1"), "Archive")
        val complete = store.finish(store.claim(queued), confirmed = true)
        val testSubject = MailMovePayloadStore(database, seeded.stores)
        val same = "Subject: Fixture\r\n\r\nFixture"
        seeded.saveMessage(account, "Archive", "77", "Subject: Wrong\r\n\r\nWrong")
        assertThat(runCatching { testSubject.releaseAfterDestinationCache(complete, "77") }.isFailure).isTrue()
        seeded.saveMessage(account, "Archive", "77", same, binding = "foreign")
        assertThat(runCatching { testSubject.releaseAfterDestinationCache(complete, "77") }.isFailure).isTrue()
        seeded.saveMessage(account, "Archive", "77", same, state = MessageDownloadState.PARTIAL)
        target.setFolderExtraNumber("imapUidValidity", 99)
        assertThat(runCatching { testSubject.releaseAfterDestinationCache(complete, "77") }.isFailure).isTrue()
        target.setFolderExtraNumber("imapUidValidity", complete.targetValidity)
        assertThat(runCatching { testSubject.releaseAfterDestinationCache(complete, "77") }.isFailure).isTrue()
        seeded.saveMessage(account, "Archive", "77", same)
        testSubject.releaseAfterDestinationCache(complete, "77")
        testSubject.releaseAfterDestinationCache(complete, "77")
        assertThat(testSubject.info(account, complete.id)).isEqualTo(null)
        assertThat(testSubject.flags(account, complete.id)).isEqualTo(emptySet())
        assertThat(store.get(account, complete.id).state).isEqualTo(MailMoveState.COMPLETE)
    }

    @Test
    fun `failed snapshot write rolls back claim and retained data and prevents network submission`() = fixture {
            database,
            account,
            store,
        ->
        seeds(database).folder(account, "INBOX").setMessageFlag("1", Flag.SEEN, true)
        database.execute(
            "CREATE TRIGGER fail_payload BEFORE INSERT ON move_payload_flags " +
                "BEGIN SELECT RAISE(ABORT,'sensitive'); END",
        )
        val queued = store.enqueue(MailMessageKey(account, "INBOX", "1"), "Archive")
        var calls = 0
        val runner = MailMoveRunner(store) { _, _, submit ->
            submit()
            calls++
        }
        assertThat(runner.run(queued, MailOperation())).isEqualTo(queued)
        assertThat(calls).isEqualTo(0)
        assertThat(MailMovePayloadStore(database, seeds(database).stores).info(account, queued.id)).isEqualTo(null)
        assertThat(StoreMailReads(seeds(database).stores).isPresent(account, "INBOX", "1")).isTrue()
    }

    @Test
    fun `schema fourteen backfills only provable original source generations for existing attempts`() {
        listOf(false, true).forEach { changedGeneration ->
            val path = directory.root.toPath().resolve("legacy-$changedGeneration.sqlite")
            lateinit var account: AccountId
            lateinit var id: String
            MailDatabase(path).use { database ->
                account = populate(database)
                // A schema-fourteen attempt predates complete-download tracking.
                seeds(database).folder(account, "INBOX").setMessageFlag("1", Flag.X_DOWNLOADED_FULL, false)
                val store = MailMoveStore(database, seeds(database).stores)
                id = store.enqueue(MailMessageKey(account, "INBOX", "1"), "Archive").id
                store.claim(store.get(account, id))
                if (changedGeneration) {
                    seeds(database).folder(account, "INBOX").setFolderExtraNumber("imapUidValidity", 99)
                }
                // The upgrade reads the older cache tables, which this version no longer writes.
                legacyInboxMessage(database, account, if (changedGeneration) 99 else 1)
                database.execute("DROP TABLE move_payload_flags")
                database.execute("DROP TABLE move_payloads")
                database.execute("PRAGMA user_version=14")
            }
            MailDatabase(path).use { database ->
                val info = MailMovePayloadStore(database, seeds(database).stores).info(account, id)
                assertThat(info != null).isEqualTo(!changedGeneration)
                if (info != null) assertThat(info.complete).isEqualTo(false)
                val action = MailMoveStore(database, seeds(database).stores).get(account, id)
                assertThat(action.state).isEqualTo(MailMoveState.UNKNOWN)
                assertThat(
                    runCatching {
                        MailMovePayloadStore(database, seeds(database).stores).releaseAfterDestinationCache(action, "1")
                    }.isFailure,
                ).isTrue()
            }
        }
    }

    @Test
    fun `schema thirteen cache bytes survive upgrade and are not implicitly assigned a current origin`() {
        val path = directory.root.toPath().resolve("mail.sqlite")
        lateinit var account: AccountId
        MailDatabase(path).use { database ->
            account = populate(database)
            legacyInboxMessage(database, account, 1)
            database.execute("UPDATE messages SET origin_binding=''")
            database.execute("ALTER TABLE messages DROP COLUMN origin_binding")
            database.execute("DROP TABLE message_origins")
            database.execute("PRAGMA user_version=13")
        }
        MailDatabase(path).use { database ->
            assertThat(
                database.query(
                    """SELECT m.origin_binding FROM messages m JOIN folders f ON f.id=m.folder
                        WHERE f.account=? AND f.server_id='INBOX' AND m.uid='1'""",
                    account.toString(),
                ) { getText(0) }.single(),
            ).isEqualTo("")
            assertThat(
                database.query("SELECT mime FROM messages") {
                    getBlob(0).decodeToString()
                }.single().endsWith("Fixture"),
            ).isTrue()
            assertThat(
                runCatching {
                    MailMoveStore(
                        database,
                        seeds(database).stores,
                    ).enqueue(MailMessageKey(account, "INBOX", "1"), "Archive")
                }.isFailure,
            ).isTrue()
        }
    }

    @Test
    fun `new intent after server change rejects old cached bytes despite matching mailbox generations`() = fixture {
            database,
            account,
            store,
        ->
        val settings = AccountSettingsStorage(database)
        val original = settings.all().single()
        val replacement = original.copy(incoming = original.incoming.copy(host = "other.example.invalid"))
        settings.update(replacement)
        seeds(
            database,
        ).folder(account, "Archive").setFolderExtraString(CACHE_BINDING_KEY, mailCacheBinding(replacement))
        val key = MailMessageKey(account, "INBOX", "1")
        assertThat(runCatching { store.enqueue(key, "Archive") }.isFailure).isTrue()
        assertThat(StoreMailReads(seeds(database).stores).isPresent(account, "INBOX", "1")).isTrue()
        assertThat(MessageOriginStore(database).binding(account, "INBOX", "1")).isEqualTo(mailCacheBinding(original))
    }

    @Test
    fun `schema twelve intents stay unbound after migration and cannot use current connection implicitly`() {
        val path = directory.root.toPath().resolve("mail.sqlite")
        lateinit var account: AccountId
        lateinit var id: String
        MailDatabase(path).use { database ->
            account = populate(database)
            id =
                MailMoveStore(
                    database,
                    seeds(database).stores,
                ).enqueue(MailMessageKey(account, "INBOX", "1"), "Archive").id
            database.execute("ALTER TABLE mail_moves DROP COLUMN binding")
            database.execute("PRAGMA user_version=12")
        }
        MailDatabase(path).use { database ->
            val store = MailMoveStore(database, seeds(database).stores)
            val recovered = store.get(account, id)
            assertThat(recovered.binding).isEqualTo("")
            assertThat(runCatching { store.claim(recovered) }.isFailure).isTrue()
            assertThat(recovered.state).isEqualTo(MailMoveState.QUEUED)
            assertThat(StoreMailReads(seeds(database).stores).uids(account, "INBOX").size).isEqualTo(1)
            store.cancelQueued(recovered)
        }
    }

    @Test
    fun `runner distinguishes preflight failure from submitted uncertainty and never retries implicitly`() = fixture {
            _,
            account,
            store,
        ->
        val queued = store.enqueue(MailMessageKey(account, "INBOX", "1"), "Archive")
        val preflight = MailMoveRunner(store) { _, _, _ -> error("Sensitive preflight details") }
        assertThat(preflight.run(queued, MailOperation())).isEqualTo(queued)
        var attempts = 0
        val testSubject = MailMoveRunner(store) { _, _, submit ->
            submit()
            attempts++
            error("Sensitive lost reply")
        }
        val unknown = testSubject.run(queued, MailOperation())
        assertThat(unknown.state).isEqualTo(MailMoveState.UNKNOWN)
        assertThat(runCatching { testSubject.run(unknown, MailOperation()) }.isFailure).isTrue()
        assertThat(attempts).isEqualTo(1)
        val retry = MailMoveRunner(store) { _, _, submit ->
            submit()
            attempts++
        }
        val completed = retry.run(unknown, MailOperation(), acknowledgeDuplicateRisk = true)
        assertThat(completed.state).isEqualTo(MailMoveState.COMPLETE)
        assertThat(completed.uncertain).isTrue()
        assertThat(attempts).isEqualTo(2)
    }

    @Test
    fun `connection replacement blocks runner before transport even with matching folder generations`() = fixture {
            database,
            account,
            store,
        ->
        val queued = store.enqueue(MailMessageKey(account, "INBOX", "1"), "Archive")
        val settings = AccountSettingsStorage(database)
        val original = settings.all().single()
        settings.update(original.copy(incoming = original.incoming.copy(host = "other.example.invalid")))
        var calls = 0
        val testSubject = MailMoveRunner(store) { _, _, _ -> calls++ }
        assertThat(runCatching { testSubject.run(queued, MailOperation()) }.isFailure).isTrue()
        assertThat(calls).isEqualTo(0)
        assertThat(store.get(account, queued.id).state).isEqualTo(MailMoveState.QUEUED)
    }

    @Test
    fun `confirmed move cannot be queued again from unchanged source cache`() = fixture { _, account, testSubject ->
        val key = MailMessageKey(account, "INBOX", "1")
        val queued = testSubject.enqueue(key, "Archive")
        testSubject.finish(testSubject.claim(queued), confirmed = true)
        assertThat(runCatching { testSubject.enqueue(key, "Archive") }.isFailure).isTrue()
    }

    @Test
    fun `uncertain moves survive restart and require duplicate risk acknowledgement for another attempt`() {
        val path = directory.root.toPath().resolve("mail.sqlite")
        lateinit var claim: MailMove
        lateinit var account: AccountId
        MailDatabase(path).use { database ->
            account = populate(database)
            val testSubject = MailMoveStore(database, seeds(database).stores)
            val queued = testSubject.enqueue(MailMessageKey(account, "INBOX", "1"), "Archive")
            claim = testSubject.claim(queued)
            assertThat(claim.state).isEqualTo(MailMoveState.WORKING)
            assertThat(testSubject.list(AccountIdFactory.create())).isEqualTo(emptyList())
        }
        MailDatabase(path).use { database ->
            val testSubject = MailMoveStore(database, seeds(database).stores)
            val recovered = testSubject.get(account, claim.id)
            assertThat(recovered.state).isEqualTo(MailMoveState.UNKNOWN)
            assertThat(recovered.uncertain).isTrue()
            assertThat(runCatching { testSubject.claim(recovered) }.isFailure).isTrue()
            val retry = testSubject.claim(recovered, acknowledgeDuplicateRisk = true)
            assertThat(retry.attempt).isEqualTo(2L)
            assertThat(testSubject.finish(claim, confirmed = true)).isEqualTo(retry)
            val complete = testSubject.finish(retry, confirmed = true)
            assertThat(complete.state).isEqualTo(MailMoveState.COMPLETE)
            assertThat(complete.uncertain).isTrue()
            assertThat(StoreMailReads(seeds(database).stores).uids(account, "INBOX").size).isEqualTo(1)
        }
    }

    @Test
    fun `same source conflicts and mailbox generation changes prevent submission without changing cache`() = fixture {
            database,
            account,
            testSubject,
        ->
        val key = MailMessageKey(account, "INBOX", "1")
        val queued = testSubject.enqueue(key, "Archive")
        assertThat(runCatching { testSubject.enqueue(key, "Archive") }.isFailure).isTrue()
        assertThat(
            runCatching {
                PendingFlagStore(database, seeds(database).stores).enqueue(account, "INBOX", "1", Flag.SEEN, true)
            }.isFailure,
        ).isTrue()
        seeds(database).folder(account, "Archive").setFolderExtraNumber("imapUidValidity", 99)
        assertThat(runCatching { testSubject.claim(queued) }.isFailure).isTrue()
        assertThat(testSubject.get(account, queued.id).state).isEqualTo(MailMoveState.QUEUED)
        testSubject.cancelQueued(queued)
        PendingFlagStore(database, seeds(database).stores).enqueue(account, "INBOX", "1", Flag.SEEN, true)
        assertThat(runCatching { testSubject.enqueue(key, "Archive") }.isFailure).isTrue()
        assertThat(StoreMailReads(seeds(database).stores).uids(account, "INBOX").size).isEqualTo(1)
    }

    @Test
    fun `in flight failure stays unknown and cannot be removed as an unsubmitted intent`() = fixture {
            _,
            account,
            testSubject,
        ->
        val queued = testSubject.enqueue(MailMessageKey(account, "INBOX", "1"), "Archive")
        val claim = testSubject.claim(queued)
        val unknown = testSubject.finish(claim, confirmed = false)
        assertThat(unknown.state).isEqualTo(MailMoveState.UNKNOWN)
        assertThat(runCatching { testSubject.cancelQueued(unknown) }.isFailure).isTrue()
        assertThat(testSubject.get(account, queued.id)).isEqualTo(unknown)
        assertThat(unknown.toString()).isEqualTo("MailMove(redacted)")
    }

    @Test
    fun `schema eleven upgrades retaining signatures and cached messages`() {
        val path = directory.root.toPath().resolve("mail.sqlite")
        lateinit var account: AccountId
        MailDatabase(path).use { database ->
            account = populate(database)
            MailSignatureStore(database).save(account, MailSignature("Fixture", enabled = true))
            database.execute("DROP TABLE mail_moves")
            database.execute("PRAGMA user_version=11")
        }
        MailDatabase(path).use { database ->
            assertThat(database.query("PRAGMA user_version") { getLong(0) }.single()).isEqualTo(20L)
            assertThat(MailSignatureStore(database).read(account).text).isEqualTo("Fixture")
            assertThat(StoreMailReads(seeds(database).stores).uids(account, "INBOX").size).isEqualTo(1)
            assertThat(MailMoveStore(database, seeds(database).stores).list(account)).isEqualTo(emptyList())
        }
    }

    private fun fixture(work: (MailDatabase, AccountId, MailMoveStore) -> Unit) {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            work(database, populate(database), MailMoveStore(database, seeds(database).stores))
        }
    }

    private fun seeds(database: MailDatabase): StoreTestFixtures = registry.of(database)

    private fun rawSize(database: MailDatabase, account: AccountId): Long =
        checkNotNull(StoreMailReads(seeds(database).stores).raw(account, "INBOX", "1")).size.toLong()

    /** Writes INBOX message 1 into the older cache tables as an earlier version did, for the upgrade tests. */
    private fun legacyInboxMessage(database: MailDatabase, account: AccountId, validity: Long) {
        val raw = checkNotNull(StoreMailReads(seeds(database).stores).raw(account, "INBOX", "1"))
        val binding = checkNotNull(MessageOriginStore(database).binding(account, "INBOX", "1"))
        database.execute(
            "INSERT INTO folders(account,server_id,name,type) VALUES(?,'INBOX','Inbox','INBOX')",
            account.toString(),
        )
        database.execute(
            "INSERT INTO messages(folder,uid,mime,origin_binding) SELECT id,'1',?,? FROM folders WHERE account=?",
            raw,
            binding,
            account.toString(),
        )
        database.execute(
            "INSERT INTO metadata(account,folder,name,number_value) " +
                "SELECT account,id,'extra:imapUidValidity',? FROM folders WHERE account=?",
            validity,
            account.toString(),
        )
    }

    private fun populate(database: MailDatabase): AccountId {
        val id = AccountIdFactory.create()
        val server =
            ServerSettings(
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
            id,
            "Fixture",
            "fixture@example.invalid",
            server,
            server.copy(type = "smtp", port = 465),
            "fixture-key",
        )
        AccountSettingsStorage(database).insert(account)
        val seeded = seeds(database)
        seeded.syncedFolder(id, "INBOX", FolderType.INBOX, validity = 1)
        seeded.syncedFolder(id, "Archive", FolderType.REGULAR, validity = 2)
        seeded.saveMessage(id, "INBOX", "1")
        return id
    }
}
