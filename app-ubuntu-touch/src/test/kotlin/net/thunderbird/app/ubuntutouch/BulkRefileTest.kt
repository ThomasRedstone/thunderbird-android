package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mail.ServerSettings
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Bulk filing against the move journal with a fake transport: no server, no real mail. */
class BulkRefileTest {
    @get:Rule val directory = TemporaryFolder()
    private val registry = StoreFixtureRegistry { directory.root }

    @After
    fun closeStores() = registry.close()

    private fun keys(account: AccountId, vararg uids: String) = uids.map { MailMessageKey(account, "INBOX", it) }

    /** Records what the server was asked to move; [beforeServer] and [afterServer] stand in for a crash. */
    private class Transport(
        val sent: MutableList<String> = mutableListOf(),
        val beforeServer: (String) -> Unit = {},
        val afterClaim: (String) -> Unit = {},
    ) : MailMoveTransport {
        override fun move(action: MailMove, operation: MailOperation, beforeSubmit: () -> Unit) {
            beforeServer(action.uid)
            beforeSubmit()
            afterClaim(action.uid)
            sent += action.uid
        }
    }

    @Test
    fun `selection is journaled then submitted and every message completes once`() = fixture { database, account ->
        val transport = Transport()
        val result = BulkRefile(
            moves(database),
        ).refile(keys(account, "1", "2", "3"), "Archive", MailOperation(), transport)

        assertThat(result).isEqualTo(RefileResult(moved = 3))
        assertThat(transport.sent).isEqualTo(listOf("1", "2", "3"))
        assertThat(moves(database).list(account).map { it.state }.distinct()).isEqualTo(listOf(MailMoveState.COMPLETE))
        assertThat(result.notice(RefileKind.ARCHIVE)).isEqualTo("Archived 3 messages.")
    }

    @Test
    fun `a message that cannot be queued is skipped and the others still move`() = fixture { database, account ->
        val transport = Transport()
        // Message 9 is not in the cache, so its intent cannot be recorded.
        val result = BulkRefile(
            moves(database),
        ).refile(keys(account, "1", "9", "2"), "Archive", MailOperation(), transport)

        assertThat(result).isEqualTo(RefileResult(moved = 2, skipped = 1))
        assertThat(transport.sent).isEqualTo(listOf("1", "2"))
    }

    @Test
    fun `a failure before the server is touched leaves queued records and stops the run`() = fixture {
            database,
            account,
        ->
        val failing = Transport(beforeServer = { error("connection lost") })
        val result = BulkRefile(moves(database)).refile(keys(account, "1", "2"), "Archive", MailOperation(), failing)

        assertThat(result).isEqualTo(RefileResult(pending = 2))
        assertThat(failing.sent).isEqualTo(emptyList())
        assertThat(
            moves(database).list(account).map {
                it.state
            },
        ).isEqualTo(listOf(MailMoveState.QUEUED, MailMoveState.QUEUED))
    }

    @Test
    fun `a crash between the journal write and the server operation loses and duplicates nothing`() {
        val path = directory.root.toPath().resolve("crash.sqlite")
        var account: AccountId? = null
        MailDatabase(path).use { database ->
            account = populate(database)
            // The process dies as the first message is about to be submitted: only the journal survives.
            val crash = Transport(beforeServer = { throw OutOfMemoryError("process died") })
            runCatching {
                BulkRefile(
                    moves(database),
                ).refile(keys(checkNotNull(account), "1", "2"), "Archive", MailOperation(), crash)
            }
            assertThat(crash.sent).isEqualTo(emptyList())
        }
        MailDatabase(path).use { database ->
            val owner = checkNotNull(account)
            assertThat(moves(database).list(owner).map { it.uid to it.state })
                .isEqualTo(listOf("1" to MailMoveState.QUEUED, "2" to MailMoveState.QUEUED))
            // Filing the same selection again does not queue a second record for a message already journaled.
            val again = BulkRefile(
                moves(database),
            ).refile(keys(owner, "1", "2", "3"), "Archive", MailOperation(), Transport())
            assertThat(again.skipped).isEqualTo(2)
            assertThat(moves(database).list(owner).count { it.uid == "1" }).isEqualTo(1)
            // The queued records are submitted by the existing review flow, once each.
            val sent = Transport()
            val runner = MailMoveRunner(moves(database), sent)
            moves(database).list(owner).filter {
                it.state == MailMoveState.QUEUED
            }.forEach { runner.run(it, MailOperation()) }
            assertThat(sent.sent.sorted()).isEqualTo(listOf("1", "2"))
        }
    }

    @Test
    fun `a crash after the claim is unknown and is never replayed`() = fixture { database, account ->
        val dies = Transport(afterClaim = { error("connection dropped after submit") })
        val result = BulkRefile(moves(database)).refile(keys(account, "1", "2"), "Archive", MailOperation(), dies)

        assertThat(result).isEqualTo(RefileResult(unknown = 1, pending = 1))
        assertThat(moves(database).list(account).map { it.state })
            .isEqualTo(listOf(MailMoveState.UNKNOWN, MailMoveState.QUEUED))
        val replay = Transport()
        val retry = BulkRefile(moves(database)).refile(keys(account, "1", "2"), "Archive", MailOperation(), replay)
        assertThat(retry.skipped).isEqualTo(2)
        assertThat(replay.sent).isEqualTo(emptyList())
    }

    private fun moves(database: MailDatabase) = MailMoveStore(database, registry.of(database).stores)

    private fun fixture(work: (MailDatabase, AccountId) -> Unit) {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { work(it, populate(it)) }
    }

    private fun populate(database: MailDatabase): AccountId {
        val id = AccountIdFactory.create()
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
        AccountSettingsStorage(database).insert(
            UtMailAccount(
                id,
                "Fixture",
                "fixture@example.invalid",
                server,
                server.copy(type = "smtp", port = 465),
                "fixture-key",
            ),
        )
        val seeded = registry.of(database)
        seeded.syncedFolder(id, "INBOX", FolderType.INBOX, validity = 1)
        seeded.syncedFolder(id, "Archive", FolderType.REGULAR, validity = 2)
        listOf("1", "2", "3").forEach { seeded.saveMessage(id, "INBOX", it) }
        return id
    }
}
