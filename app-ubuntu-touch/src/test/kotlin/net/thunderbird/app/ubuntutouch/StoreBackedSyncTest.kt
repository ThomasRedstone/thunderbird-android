package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import com.fsck.k9.backend.api.BackendFolder.MoreMessages
import com.fsck.k9.backend.api.FolderInfo
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mail.MessageDownloadState
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.internet.MimeMessage
import java.util.UUID
import kotlinx.coroutines.test.runTest
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Sync writes through Thunderbird's K9BackendStorage land in its store, and the list reads them back from it. */
class StoreBackedSyncTest {
    @get:Rule val directory = TemporaryFolder()
    private var previousTempDirectory: java.io.File? = null

    @Before
    fun prepare() {
        previousTempDirectory = BinaryTempFileBody.getTempDirectory()
        BinaryTempFileBody.setTempDirectory(directory.root)
    }

    @After
    fun restore() = BinaryTempFileBody.setTempDirectory(previousTempDirectory)

    @Test
    fun `sync writes reach the store and the repository lists them from it`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            UtMessageStoreProvider(directory.root.toPath(), TestLogger()).use { stores ->
                val (account, manager) = createAccount(database)
                val legacy = PersistentBackendStorage(database, account.toString())
                val testSubject = MirroredBackendStorage(stores.backendStorage(account), legacy)
                testSubject.createFolderUpdater().use {
                    it.createFolders(listOf(FolderInfo("INBOX", "Inbox", FolderType.INBOX)))
                }
                val folder = testSubject.getFolder("INBOX")
                assertThat(folder.visibleLimit).isEqualTo(UT_FOLDER_VISIBLE_LIMIT)
                folder.saveMessage(message("1", "Older", "Mon, 26 Oct 2026 01:00:00 +0000"), MessageDownloadState.FULL)
                folder.saveMessage(message("2", "Newer", "Tue, 27 Oct 2026 01:00:00 +0000"), MessageDownloadState.FULL)
                folder.setMessageFlag("2", Flag.SEEN, true)
                folder.setMoreMessages(MoreMessages.FALSE)
                folder.setLastChecked(5L)

                assertThat(stores.get(account).getMessageServerIds(1L)).isEqualTo(setOf("1", "2"))
                assertThat(legacy.getFolder("INBOX").getMessageServerIds()).isEqualTo(setOf("1", "2"))

                val repository = PersistentLiveMailRepository(
                    database,
                    ForegroundMailSessionFactory(
                        manager,
                        database,
                        JvmTrustedSocketFactory(),
                        TestLogger(),
                        directory.root.toPath().resolve("mime"),
                        stores = stores,
                    ),
                    stores = stores,
                )
                assertThat(repository.folders(account).map { it.id to it.name }).containsExactly("INBOX" to "Inbox")
                assertThat(repository.neverChecked(account, "INBOX")).isFalse()
                val listed = repository.messages(account, "INBOX")
                assertThat(listed.map { it.id }).containsExactly("2", "1")
                assertThat(listed.map { it.subject }).containsExactly("Newer", "Older")
                assertThat(listed.map { it.unread }).containsExactly(false, true)
                // The list came from the store: removing the mirror's copy changes nothing.
                legacy.getFolder("INBOX").clearAllMessages()
                assertThat(repository.messages(account, "INBOX").size).isEqualTo(2)
                assertThat(stores.get(account).getMessageFlags(1L, "2").contains(Flag.SEEN)).isTrue()
            }
        }
    }

    @Test
    fun `folders already in the older cache do not break the first sync into the store`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            UtMessageStoreProvider(directory.root.toPath(), TestLogger()).use { stores ->
                val account = AccountIdFactory.create()
                val legacy = PersistentBackendStorage(database, account.toString())
                legacy.createFolderUpdater().use {
                    it.createFolders(listOf(FolderInfo("INBOX", "Inbox", FolderType.INBOX)))
                }
                legacy.getFolder(
                    "INBOX",
                ).saveMessage(message("1", "Cached", "Mon, 26 Oct 2026 01:00:00 +0000"), MessageDownloadState.FULL)
                val testSubject = MirroredBackendStorage(stores.backendStorage(account), legacy)
                assertThat(testSubject.getFolderServerIds()).isEqualTo(emptyList())
                testSubject.createFolderUpdater().use {
                    it.createFolders(listOf(FolderInfo("INBOX", "Inbox", FolderType.INBOX)))
                }
                testSubject.getFolder("INBOX")
                    .saveMessage(message("1", "Cached", "Mon, 26 Oct 2026 01:00:00 +0000"), MessageDownloadState.FULL)
                assertThat(testSubject.getFolder("INBOX").getMessageServerIds()).isEqualTo(setOf("1"))
                assertThat(legacy.getFolder("INBOX").getMessageServerIds()).isEqualTo(setOf("1"))
            }
        }
    }

    @Test
    fun `an upgrade from a cache that already has data shows no old folders and syncs every folder first`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            UtMessageStoreProvider(directory.root.toPath(), TestLogger()).use { stores ->
                val (account, manager) = createAccount(database)
                val legacy = PersistentBackendStorage(database, account.toString())
                legacy.createFolderUpdater().use {
                    it.createFolders(listOf(FolderInfo("INBOX", "Inbox", FolderType.INBOX)))
                }
                legacy.getFolder("INBOX").setLastChecked(9L)
                legacy.getFolder("INBOX")
                    .saveMessage(message("1", "Cached", "Mon, 26 Oct 2026 01:00:00 +0000"), MessageDownloadState.FULL)
                val repository = PersistentLiveMailRepository(
                    database,
                    ForegroundMailSessionFactory(
                        manager,
                        database,
                        JvmTrustedSocketFactory(),
                        TestLogger(),
                        directory.root.toPath().resolve("mime"),
                        stores = stores,
                    ),
                    stores = stores,
                )

                assertThat(repository.folders(account)).isEqualTo(emptyList())
                assertThat(repository.neverChecked(account, "INBOX")).isTrue()

                // Once the store holds the synced folder with mail, it is no longer never-checked.
                val storage = stores.backendStorage(account)
                storage.createFolderUpdater().use {
                    it.createFolders(listOf(FolderInfo("INBOX", "Inbox", FolderType.INBOX)))
                }
                assertThat(repository.neverChecked(account, "INBOX")).isTrue()
                val folder = storage.getFolder("INBOX")
                folder.saveMessage(message("1", "Cached", "Mon, 26 Oct 2026 01:00:00 +0000"), MessageDownloadState.FULL)
                assertThat(repository.neverChecked(account, "INBOX")).isTrue()
                folder.setLastChecked(5L)
                assertThat(repository.neverChecked(account, "INBOX")).isFalse()
                assertThat(repository.folders(account).map { it.id }).containsExactly("INBOX")
            }
        }
    }

    @Test
    fun `content source and summary come from the store with nothing in the older cache`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            UtMessageStoreProvider(directory.root.toPath(), TestLogger()).use { stores ->
                val (account, manager) = createAccount(database)
                stores.seedMessage(
                    account,
                    "7",
                    "From: sender@example.invalid\r\nSubject: Stored only\r\n\r\nStored body",
                    flags = setOf(Flag.SEEN),
                )
                stores.seedMessage(
                    account,
                    "8",
                    "From: sender@example.invalid\r\nSubject: Header only\r\n\r\n",
                    state = MessageDownloadState.ENVELOPE,
                )
                val repository = PersistentLiveMailRepository(
                    database,
                    ForegroundMailSessionFactory(
                        manager,
                        database,
                        JvmTrustedSocketFactory(),
                        TestLogger(),
                        directory.root.toPath().resolve("mime"),
                        stores = stores,
                    ),
                    stores = stores,
                )
                assertThat(PersistentBackendStorage(database, account.toString()).getFolderServerIds())
                    .isEqualTo(emptyList())
                assertThat(repository.messages(account, "INBOX").map { it.subject }.toSet())
                    .isEqualTo(setOf("Stored only", "Header only"))
                val full = repository.content(account, "INBOX", "7")
                assertThat(full.body.trim()).isEqualTo("Stored body")
                assertThat(full.complete).isTrue()
                assertThat(full.summary.unread).isFalse()
                val partial = repository.content(account, "INBOX", "8")
                assertThat(partial.complete).isFalse()
                val source = repository.source(account, "INBOX", "7", 0)
                assertThat(source.text.contains("Subject: Stored only")).isTrue()
                assertThat(source.complete).isTrue()
                assertThat(runCatching { repository.content(account, "INBOX", "missing") }.isFailure).isTrue()
            }
        }
    }

    private fun createAccount(database: MailDatabase): Pair<AccountId, UtAccountManager> {
        val account = AccountIdFactory.create()
        val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
        val server = ServerSettings(
            "imap",
            "mail.example.invalid",
            993,
            ConnectionSecurity.SSL_TLS_REQUIRED,
            AuthType.PLAIN,
            "fixture@example.invalid",
            null,
            null,
        )
        manager.createWithPasswords(
            UtMailAccount(
                account,
                "Fixture",
                "fixture@example.invalid",
                server,
                server.copy(type = "smtp", port = 465),
                UUID.randomUUID().toString(),
            ),
            AccountPasswords("incoming", "outgoing"),
        )
        return account to manager
    }

    private fun message(uid: String, subject: String, date: String): MimeMessage = MimeMessage.parseMimeMessage(
        (
            "From: sender@example.invalid\r\nTo: recipient@example.invalid\r\nSubject: $subject\r\nDate: $date\r\n" +
                "Message-ID: <$uid@example.invalid>\r\nContent-Type: text/plain; charset=utf-8\r\n\r\nSynthetic body.\r\n"
            )
            .byteInputStream(),
        true,
        silentEngineLogger,
    ).apply { this.uid = uid }
}
