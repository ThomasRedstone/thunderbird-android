package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import com.fsck.k9.backend.api.FolderInfo
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mail.MessageDownloadState
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.internet.MimeMessage
import kotlinx.coroutines.test.runTest
import net.thunderbird.components.core.logging.DefaultLogger
import net.thunderbird.components.core.logging.LogEvent
import net.thunderbird.components.core.logging.LogLevel
import net.thunderbird.components.core.logging.LogSink
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Thunderbird's folder, account and everywhere searches, run over real message stores of two accounts. */
class SearchWideStoreTest {
    @get:Rule val directory = TemporaryFolder()
    private val first = AccountIdFactory.create()
    private val second = AccountIdFactory.create()

    @Test
    fun `account scope finds a match in a folder that is not open and folder scope does not`() = withRepository {
        assertThat(search(first, "INBOX", "ledgerneedle", {})).isEmpty()

        val hits = searchAccount(first, "ledgerneedle", {})

        assertThat(hits.map { it.account to it.folder.id }).isEqualTo(listOf(first to "Archive"))
        assertThat(hits.single().message.subject).isEqualTo("Ledger in first archive")
    }

    @Test
    fun `account scope stays inside its account`() = withRepository {
        val hits = searchAccount(first, "sharedneedle", {})

        assertThat(hits.map { it.account }.toSet()).isEqualTo(setOf(first))
        assertThat(hits.map { it.folder.id }).containsExactlyInAnyOrder("INBOX", "Archive")
    }

    @Test
    fun `all accounts scope finds matches in two accounts and in each folder`() = withRepository {
        val hits = searchAccounts(listOf(first, second), "sharedneedle", {})

        assertThat(hits.map { it.account to it.folder.id }).containsExactlyInAnyOrder(
            first to "INBOX",
            first to "Archive",
            second to "Archive",
        )
    }

    @Test
    fun `a blank search lists every folder of every account`() = withRepository {
        assertThat(searchAccounts(listOf(first, second), " ", {}).size).isEqualTo(4)
        assertThat(searchAccount(second, "", {}).size).isEqualTo(2)
    }

    @Test
    fun `text the store cannot run still finds the literal matches`() = withRepository {
        assertThat(searchAccounts(listOf(first, second), "sharedneedle\"", {})).isEmpty()
    }

    private fun withRepository(block: PersistentLiveMailRepository.() -> Unit) = runTest {
        val previous = BinaryTempFileBody.getTempDirectory()
        BinaryTempFileBody.setTempDirectory(directory.root)
        try {
            UtMessageStoreProvider(directory.root.toPath(), TestLogger()).use { seeding -> seed(seeding) }
            val stores = UtMessageStoreProvider(directory.root.toPath(), TestLogger())
            MailDatabase(directory.root.toPath().resolve("search-wide.sqlite")).use { database ->
                val logger = DefaultLogger(object : LogSink {
                    override val level = LogLevel.VERBOSE
                    override fun log(event: LogEvent) = error("Search must not log mail")
                })
                val sessions = ForegroundMailSessionFactory(
                    UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore()),
                    database,
                    JvmTrustedSocketFactory(),
                    logger,
                    directory.root.toPath(),
                    stores = stores,
                )
                PersistentLiveMailRepository(database, sessions, stores).block()
            }
            stores.close()
        } finally {
            BinaryTempFileBody.setTempDirectory(previous)
        }
    }

    private suspend fun seed(stores: UtMessageStoreProvider) {
        save(stores, first, "INBOX", "First inbox", "sharedneedle")
        save(stores, first, "Archive", "Ledger in first archive", "sharedneedle ledgerneedle")
        save(stores, second, "INBOX", "Second inbox", "nothing")
        save(stores, second, "Archive", "Second archive", "sharedneedle")
    }

    private suspend fun save(
        stores: UtMessageStoreProvider,
        account: AccountId,
        folder: String,
        subject: String,
        body: String,
    ) {
        val local = stores.backendStorage(account)
        if (folder == "INBOX") {
            local.createFolderUpdater().use {
                it.createFolders(
                    listOf(
                        FolderInfo("INBOX", "Inbox", FolderType.INBOX),
                        FolderInfo("Archive", "Archive", FolderType.ARCHIVE),
                    ),
                )
            }
        }
        local.getFolder(folder).saveMessage(
            MimeMessage.parseMimeMessage(
                "From: Alice <alice@example.invalid>\r\nSubject: $subject\r\n\r\n$body".byteInputStream(),
                true,
                silentEngineLogger,
            ).apply { uid = "1" },
            MessageDownloadState.FULL,
        )
    }
}
