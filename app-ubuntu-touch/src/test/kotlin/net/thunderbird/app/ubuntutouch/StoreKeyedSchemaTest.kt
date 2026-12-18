package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mail.ServerSettings
import java.nio.file.Files
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StoreKeyedSchemaTest {
    @get:Rule val directory = TemporaryFolder()
    private val registry = StoreFixtureRegistry { directory.root }

    @After
    fun closeStores() = registry.close()

    @Test
    fun `schema nineteen with queued flags moves roles and origins upgrades keyed by server ids`() {
        val path = directory.root.toPath().resolve("mail.sqlite")
        lateinit var account: UtMailAccount
        lateinit var moveId: String
        MailDatabase(path).use { database ->
            account = seed(database)
            val seeds = registry.of(database)
            moveId =
                MailMoveStore(database, seeds.stores).enqueue(MailMessageKey(account.id, "INBOX", "1"), "Archive").id
            // Version nineteen kept folders and roles in the older cache tables, which this version no longer writes.
            val inbox = legacyFolders(database, account.id.toString(), mailCacheBinding(account))
            database.execute(
                """INSERT INTO metadata(account,folder,name,text_value)
                    SELECT account,id,'extra:ut-mail-role-ARCHIVE',? FROM folders
                    WHERE account=? AND server_id='Archive'""",
                mailCacheBinding(account),
                account.id.toString(),
            )
            legacyPendingFlag(database, account.id.toString(), inbox)
            database.execute("DROP TABLE message_origins")
            database.execute("DROP TABLE folder_roles")
            database.execute("PRAGMA user_version=19")
        }
        registry.close()
        MailDatabase(path).use { database ->
            val stores = registry.of(database).stores
            assertThat(database.query("PRAGMA user_version") { getLong(0) }.single()).isEqualTo(21L)
            val queued = PendingFlagStore(database, stores).list(account.id).single()
            assertThat(queued.folder).isEqualTo("INBOX")
            assertThat(queued.uid).isEqualTo("1")
            assertThat(queued.flag).isEqualTo(Flag.FLAGGED)
            assertThat(queued.uidValidity).isEqualTo(1L)
            assertThat(MailMoveStore(database, stores).get(account.id, moveId).state).isEqualTo(MailMoveState.QUEUED)
            assertThat(MessageOriginStore(database).binding(account.id, "INBOX", "1"))
                .isEqualTo(mailCacheBinding(account))
            assertThat(MailFolderRoleStore(database, stores).read(account))
                .isEqualTo(mapOf(MailFolderRole.ARCHIVE to "Archive"))
            assertThat(
                database.query("SELECT count(*) FROM metadata WHERE name LIKE 'extra:ut-mail-role-%'") { getLong(0) }
                    .single(),
            ).isEqualTo(0L)
            assertThat(PendingFlagStore(database, stores).overlay(account.id, "INBOX", "1", emptySet()))
                .isEqualTo(setOf(Flag.FLAGGED))
        }
    }

    /** Inserts the folders an earlier version kept in the older cache; returns the INBOX row id. */
    private fun legacyFolders(database: MailDatabase, account: String, binding: String): Long {
        database.execute(
            "INSERT INTO folders(account,server_id,name,type) " +
                "VALUES(?,'INBOX','Inbox','INBOX'),(?,'Archive','Archive','REGULAR')",
            account,
            account,
        )
        val inbox = database.query("SELECT id FROM folders WHERE account=? AND server_id='INBOX'", account) {
            getLong(0)
        }.single()
        database.execute("INSERT INTO messages(folder,uid,mime,origin_binding) VALUES(?,'1',x'00',?)", inbox, binding)
        return inbox
    }

    /** A queued flag as version nineteen kept it: by the older cache's folder id. */
    private fun legacyPendingFlag(database: MailDatabase, account: String, inbox: Long) {
        database.execute("DROP TABLE pending_flags")
        database.execute(
            """CREATE TABLE pending_flags (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                account TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
                folder INTEGER NOT NULL REFERENCES folders(id) ON DELETE CASCADE, uid TEXT NOT NULL,
                flag TEXT NOT NULL, enabled INTEGER NOT NULL, uid_validity INTEGER NOT NULL,
                UNIQUE(account,folder,uid,flag))""",
        )
        database.execute(
            "INSERT INTO pending_flags(account,folder,uid,flag,enabled,uid_validity) VALUES(?,?,?,?,?,?)",
            account,
            inbox,
            "1",
            "FLAGGED",
            1,
            1,
        )
    }

    @Test
    fun `origins follow the messages and folders sync removes`() {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val account = seed(database)
            val seeds = registry.of(database)
            seeds.saveMessage(account.id, "INBOX", "2")
            seeds.saveMessage(account.id, "Archive", "7")
            val origins = MessageOriginStore(database)
            assertThat(origins.binding(account.id, "INBOX", "2")).isEqualTo(mailCacheBinding(account))
            seeds.folder(account.id, "INBOX").destroyMessages(listOf("2"))
            assertThat(origins.binding(account.id, "INBOX", "2")).isNull()
            assertThat(origins.binding(account.id, "INBOX", "1")).isEqualTo(mailCacheBinding(account))
            seeds.folder(account.id, "INBOX").clearAllMessages()
            assertThat(origins.binding(account.id, "INBOX", "1")).isNull()
            assertThat(origins.binding(account.id, "Archive", "7")).isEqualTo(mailCacheBinding(account))
            seeds.storage(account.id).createFolderUpdater().use { it.deleteFolders(listOf("Archive")) }
            assertThat(origins.binding(account.id, "Archive", "7")).isNull()
        }
    }

    @Test
    fun `removing an account removes its UT state and its store files`() {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val account = seed(database)
            val other = seed(database)
            val stores = registry.of(database).stores
            MailFolderRoleStore(database, stores).configure(account, MailFolderRole.ARCHIVE, "Archive")
            PendingFlagStore(database, stores).enqueue(account.id, "INBOX", "1", Flag.SEEN, true)
            MailFolderRoleStore(database, stores).configure(other, MailFolderRole.ARCHIVE, "Archive")
            val storeDirectory = directory.root.toPath().resolve("thunderbird-store")
            fun files(id: String) = Files.list(storeDirectory).use { list ->
                list.map { it.fileName.toString() }.filter { it.startsWith(id) }.toList()
            }
            assertThat(files(account.id.toString()).isEmpty()).isFalse()
            AccountSettingsStorage(database).delete(account.id)
            stores.delete(account.id)
            for (table in listOf("message_origins", "folder_roles", "pending_flags")) {
                assertThat(
                    database.query("SELECT count(*) FROM $table WHERE account=?", account.id.toString()) {
                        getLong(0)
                    }.single(),
                ).isEqualTo(0L)
            }
            assertThat(files(account.id.toString())).isEqualTo(emptyList())
            assertThat(files(other.id.toString()).isEmpty()).isFalse()
            assertThat(MailFolderRoleStore(database, stores).read(other))
                .isEqualTo(mapOf(MailFolderRole.ARCHIVE to "Archive"))
        }
    }

    private fun seed(database: MailDatabase): UtMailAccount {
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
        val account = UtMailAccount(
            AccountIdFactory.create(),
            "Fixture",
            "fixture@example.invalid",
            server,
            server.copy(type = "smtp", port = 465),
            "fixture-key",
        )
        AccountSettingsStorage(database).insert(account)
        val seeds = registry.of(database)
        seeds.syncedFolder(account.id, "INBOX", FolderType.INBOX, validity = 1)
        seeds.syncedFolder(account.id, "Archive", FolderType.REGULAR, validity = 2)
        seeds.saveMessage(account.id, "INBOX", "1")
        return account
    }
}
