package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mail.ServerSettings
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.app.ubuntutouch.ui.canonicalFilings
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A move destination must be able to accept the message: a folder never synced on this connection is not offered. */
class MoveDestinationReadinessTest {
    @get:Rule val directory = TemporaryFolder()
    private val registry = StoreFixtureRegistry { directory.root }

    @After
    fun closeStores() = registry.close()

    private val inbox = MailFolder("INBOX", "Inbox")
    private val archive = MailFolder("Archive", "Archive")
    private val fresh = MailFolder("Fresh", "Fresh")

    @Test
    fun `bulk move targets leave out folders that cannot accept a move`() {
        val state = LiveMailState(
            emptyList(),
            account = AccountIdFactory.create(),
            folders = listOf(inbox, archive, fresh),
            folder = inbox,
            moveBlocked = setOf("Fresh"),
        )
        assertThat(state.canonicalFilings().targets.map { it.id }).isEqualTo(listOf("Archive"))
        assertThat(state.canRefile(MailSelectionAction.Refile(RefileKind.MOVE, "Fresh"))).isEqualTo(false)
    }

    @Test
    fun `only folders synced on this connection with a validity accept moves`() {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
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
            val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
            val seeds = registry.of(database)
            seeds.syncedFolder(id, "INBOX", FolderType.INBOX, validity = 1)
            seeds.syncedFolder(id, "Foreign", validity = 2, binding = "another connection")
            seeds.createFolders(id, com.fsck.k9.backend.api.FolderInfo("Never", "Never", FolderType.REGULAR))
            val repository = PersistentLiveMailRepository(
                database,
                ForegroundMailSessionFactory(
                    manager,
                    database,
                    JvmTrustedSocketFactory(),
                    TestLogger(),
                    directory.root.toPath().resolve("mime"),
                    stores = seeds.stores,
                ),
                seeds.stores,
                accounts = manager,
            )
            assertThat(repository.canAcceptMoves(id, "INBOX")).isEqualTo(true)
            assertThat(repository.canAcceptMoves(id, "Foreign")).isEqualTo(false)
            assertThat(repository.canAcceptMoves(id, "Never")).isEqualTo(false)
            assertThat(repository.canAcceptMoves(id, "Absent")).isEqualTo(false)
        }
    }
}
