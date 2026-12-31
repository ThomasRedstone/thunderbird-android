package net.thunderbird.app.ubuntutouch.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import com.fsck.k9.helper.HttpsUnsubscribeUri
import com.fsck.k9.helper.MailtoUnsubscribeUri
import com.fsck.k9.helper.UnsubscribeUri
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import net.thunderbird.app.ubuntutouch.AccountPasswords
import net.thunderbird.app.ubuntutouch.AccountSettingsStorage
import net.thunderbird.app.ubuntutouch.CachedSearchScope
import net.thunderbird.app.ubuntutouch.FakeCredentialStore
import net.thunderbird.app.ubuntutouch.LiveMailRepository
import net.thunderbird.app.ubuntutouch.MailContent
import net.thunderbird.app.ubuntutouch.MailDatabase
import net.thunderbird.app.ubuntutouch.MailFolder
import net.thunderbird.app.ubuntutouch.MailMessageKey
import net.thunderbird.app.ubuntutouch.MailOperation
import net.thunderbird.app.ubuntutouch.MailSummary
import net.thunderbird.app.ubuntutouch.RefileKind
import net.thunderbird.app.ubuntutouch.RefileResult
import net.thunderbird.app.ubuntutouch.ResponseMode
import net.thunderbird.app.ubuntutouch.ResponseSeed
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.app.ubuntutouch.UtMailAccount
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val RELOAD_CHANCE_MILLIS = 300L

class LiveMailViewModelTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `cached reload refreshes reader list after another owner changes cache without network`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val accounts = manager(database)
            val repository = FakeLiveMailRepository()
            val testSubject = LiveMailViewModel(accounts, repository, backgroundScope)
            testSubject.event(LiveMailEvent.OpenAccount(accounts.findAll().single().id))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenFolder(repository.folder))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenMessage("1"))
            testSubject.state.first { !it.busy }
            repository.summary = repository.summary.copy(subject = "Changed cached message")
            testSubject.event(LiveMailEvent.ReloadCached)
            val refreshed = testSubject.state.first { !it.busy }
            assertThat(refreshed.content).isEqualTo(null)
            assertThat(refreshed.messages.single().subject).isEqualTo("Changed cached message")
            assertThat(repository.refreshes).isEqualTo(0)
        }
    }

    @Test
    fun `opening an account at a folder lists that folder's messages`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = manager(database)
            val repository = FakeLiveMailRepository()
            val testSubject = LiveMailViewModel(manager, repository, backgroundScope)

            testSubject.event(LiveMailEvent.OpenAccount(manager.findAll().single().id, folder = repository.folder))
            val opened = testSubject.state.first { !it.busy }

            assertThat(opened.folder).isEqualTo(repository.folder)
            assertThat(opened.messages.map { it.subject }).isEqualTo(listOf(repository.summary.subject))
        }
    }

    @Test
    fun `opening a folder that was never checked syncs it from the server`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = manager(database)
            val repository = FakeLiveMailRepository()
            repository.neverCheckedFolders += repository.folder.id
            val testSubject = LiveMailViewModel(manager, repository, backgroundScope)
            // opening the account opens its never-checked Inbox, so that sync is the first
            testSubject.event(LiveMailEvent.OpenAccount(manager.findAll().single().id))
            val opened = testSubject.state.first { !it.busy }
            assertThat(opened.folder).isEqualTo(repository.folder)
            assertThat(repository.refreshes).isEqualTo(1)

            testSubject.event(LiveMailEvent.OpenFolder(repository.folder))
            testSubject.state.first { !it.busy }

            assertThat(repository.refreshes).isEqualTo(2)
        }
    }

    @Test
    fun `opening the default account at app start syncs its folder list and inbox even with a populated cache`() =
        runTest {
            MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
                val manager = manager(database)
                val repository = FakeLiveMailRepository()
                val testSubject = LiveMailViewModel(manager, repository, backgroundScope)

                testSubject.event(LiveMailEvent.OpenAccount(manager.findAll().single().id, startup = true))
                testSubject.state.first { !it.busy }

                assertThat(repository.startupRefreshes).isEqualTo(1)
                assertThat(repository.refreshes).isEqualTo(0)
            }
        }

    @Test
    fun `opening an account by hand does not sync when its folders are already known`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = manager(database)
            val repository = FakeLiveMailRepository()
            val testSubject = LiveMailViewModel(manager, repository, backgroundScope)

            testSubject.event(LiveMailEvent.OpenAccount(manager.findAll().single().id))
            testSubject.state.first { !it.busy }

            assertThat(repository.startupRefreshes).isEqualTo(0)
            assertThat(repository.refreshes).isEqualTo(0)
        }
    }

    @Test
    fun `search on server runs only for a typed folder query and lists the stored matches`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = manager(database)
            val repository = FakeLiveMailRepository()
            val testSubject = LiveMailViewModel(manager, repository, backgroundScope)
            testSubject.event(LiveMailEvent.OpenAccount(manager.findAll().single().id))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenFolder(repository.folder))
            testSubject.state.first { !it.busy }

            testSubject.event(LiveMailEvent.SearchOnServer)
            assertThat(repository.serverSearches).isEqualTo(emptyList())

            testSubject.event(LiveMailEvent.Search("Fixture"))
            testSubject.state.first { !it.busy }
            assertThat(testSubject.state.value.serverSearch).isTrue()
            testSubject.event(LiveMailEvent.SearchOnServer)
            val shown = testSubject.state.first { !it.busy }

            assertThat(repository.serverSearches).isEqualTo(listOf("INBOX:Fixture"))
            assertThat(shown.query).isEqualTo("Fixture")
            assertThat(shown.serverSearchFailed).isFalse()
            assertThat(shown.messages.map { it.id }).isEqualTo(listOf("1"))
        }
    }

    @Test
    fun `a failed search on server says so with Thunderbirds own string and keeps the cache`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = manager(database)
            val repository = FakeLiveMailRepository().apply { failServerSearch = true }
            val testSubject = LiveMailViewModel(manager, repository, backgroundScope)
            testSubject.event(LiveMailEvent.OpenAccount(manager.findAll().single().id))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenFolder(repository.folder))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.Search("Fixture"))
            testSubject.state.first { !it.busy }

            testSubject.event(LiveMailEvent.SearchOnServer)
            val shown = testSubject.state.first { !it.busy }

            assertThat(shown.serverSearchFailed).isTrue()
            assertThat(shown.notice).isNull()
            assertThat(shown.query).isEqualTo("Fixture")
            assertThat(shown.messages.map { it.id }).isEqualTo(listOf("1"))
            testSubject.event(LiveMailEvent.Search("Fixture"))
            assertThat(testSubject.state.first { !it.busy }.serverSearchFailed).isFalse()
        }
    }

    @Test
    fun `cached navigation is offline and failed refresh preserves readable mail`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = manager(database)
            val repository = FakeLiveMailRepository()
            val testSubject = LiveMailViewModel(manager, repository, backgroundScope)
            testSubject.event(LiveMailEvent.OpenAccount(manager.findAll().single().id))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenFolder(repository.folder))
            testSubject.state.first { !it.busy }
            assertThat(repository.refreshes).isEqualTo(0)
            testSubject.event(LiveMailEvent.Refresh)
            testSubject.state.first { !it.busy }
            assertThat(testSubject.state.value.messages).isEqualTo(listOf(repository.summary))
            assertThat(testSubject.state.value.notice.orEmpty().contains("Cached mail is retained")).isTrue()
            assertThat(testSubject.state.value.notice.orEmpty().contains("sensitive-server-response")).isFalse()
            testSubject.event(LiveMailEvent.OpenMessage(repository.summary.id))
            testSubject.state.first { !it.busy }
            assertThat(testSubject.state.value.content?.body).isEqualTo("Cached body")
            assertThat(repository.refreshes).isEqualTo(1)
            testSubject.event(LiveMailEvent.Download)
            testSubject.state.first { !it.busy }
            assertThat(testSubject.state.value.content?.complete).isEqualTo(true)
            testSubject.event(LiveMailEvent.Back)
            assertThat(testSubject.state.value.folder).isEqualTo(repository.folder)
        }
    }

    @Test
    fun `busy operation prevents account and folder changes`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = manager(database)
            val testSubject = LiveMailViewModel(manager, FakeLiveMailRepository(), backgroundScope)
            val account = manager.findAll().single().id
            testSubject.event(LiveMailEvent.OpenAccount(account))
            assertThat(testSubject.state.value.busy).isTrue()
            testSubject.event(LiveMailEvent.Back)
            assertThat(testSubject.state.value.account).isEqualTo(account)
            testSubject.state.first { !it.busy }
        }
    }

    @Test
    fun `local flags update reader without networking and discarding needs explicit confirmation`() = runTest {
        MailDatabase(directory.root.toPath().resolve("flags.sqlite")).use { database ->
            val manager = manager(database)
            val repository = FakeLiveMailRepository()
            val testSubject = LiveMailViewModel(manager, repository, backgroundScope)
            testSubject.event(LiveMailEvent.OpenAccount(manager.findAll().single().id))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenFolder(repository.folder))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenMessage(repository.summary.id))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.ChangeFlag(Flag.SEEN, true))
            assertThat(testSubject.flushForClose()).isTrue()
            assertThat(testSubject.state.value.content?.summary?.unread).isEqualTo(false)
            assertThat(testSubject.state.value.pendingActions).isEqualTo(1)
            assertThat(repository.refreshes).isEqualTo(0)
            testSubject.event(LiveMailEvent.ConfirmDiscard)
            assertThat(repository.pending).isEqualTo(1)
            testSubject.event(LiveMailEvent.DiscardPending)
            testSubject.event(LiveMailEvent.CancelDiscard)
            testSubject.event(LiveMailEvent.ConfirmDiscard)
            assertThat(repository.pending).isEqualTo(1)
            testSubject.event(LiveMailEvent.DiscardPending)
            testSubject.event(LiveMailEvent.ConfirmDiscard)
            testSubject.state.first { !it.busy }
            assertThat(testSubject.state.value.pendingActions).isEqualTo(0)
            assertThat(repository.refreshes).isEqualTo(0)
            repository.failFlag = true
            testSubject.event(LiveMailEvent.ChangeFlag(Flag.FLAGGED, true))
            assertThat(testSubject.flushForClose()).isFalse()
            assertThat(testSubject.state.value.content?.summary?.starred).isEqualTo(false)
            assertThat(testSubject.state.value.notice != null).isTrue()
            assertThat(testSubject.flushForClose()).isTrue()
        }
    }

    @Test
    fun `marking unread with return to list closes the open message`() = runTest {
        MailDatabase(directory.root.toPath().resolve("unread.sqlite")).use { database ->
            val manager = manager(database)
            val repository = FakeLiveMailRepository()
            val testSubject = LiveMailViewModel(manager, repository, backgroundScope)
            testSubject.event(LiveMailEvent.OpenAccount(manager.findAll().single().id))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenFolder(repository.folder))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenMessage(repository.summary.id))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.ChangeFlag(Flag.SEEN, false, returnToList = true))
            testSubject.state.first { !it.busy && it.content == null }
            assertThat(testSubject.state.value.folder).isEqualTo(repository.folder)
        }
    }

    @Test
    fun `response creates one local compose request and close waits for the saved draft`() = runTest {
        MailDatabase(directory.root.toPath().resolve("response.sqlite")).use { database ->
            val manager = manager(database)
            val repository = FakeLiveMailRepository()
            val testSubject = LiveMailViewModel(manager, repository, backgroundScope)
            val account = manager.findAll().single().id
            testSubject.event(LiveMailEvent.OpenAccount(account))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenFolder(repository.folder))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenMessage(repository.summary.id))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.Respond(ResponseMode.REPLY_ALL))
            testSubject.event(LiveMailEvent.Respond(ResponseMode.REPLY_ALL))
            assertThat(testSubject.flushForClose()).isTrue()
            assertThat(repository.responses).isEqualTo(1)
            assertThat(testSubject.state.value.composeRequest).isEqualTo(ComposeRequest(account, "response-draft"))
            assertThat(repository.refreshes).isEqualTo(0)
        }
    }

    @Test
    fun `a mailto unsubscribe link opens a draft for the reader to send`() = runTest {
        MailDatabase(directory.root.toPath().resolve("unsubscribe-mailto.sqlite")).use { database ->
            val manager = manager(database)
            val repository = FakeLiveMailRepository().apply {
                unsubscribe = MailtoUnsubscribeUri(
                    java.net.URI("mailto:leave@example.org?subject=unsubscribe%20me&body=Please%20remove"),
                )
            }
            val opened = mutableListOf<java.net.URI>()
            val testSubject = LiveMailViewModel(manager, repository, backgroundScope, linkOpener = { opened += it })
            val account = manager.findAll().single().id
            testSubject.event(LiveMailEvent.OpenAccount(account))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenFolder(repository.folder))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenMessage(repository.summary.id))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.Unsubscribe)
            val request = testSubject.state.first { it.composeRequest != null }.composeRequest
            assertThat(request).isEqualTo(ComposeRequest(account, "unsubscribe-draft"))
            val seed = repository.composed.single()
            assertThat(seed.to).isEqualTo("leave@example.org")
            assertThat(seed.subject).isEqualTo("unsubscribe me")
            assertThat(seed.body).isEqualTo("Please remove")
            assertThat(opened).isEqualTo(emptyList())
        }
    }

    @Test
    fun `an https unsubscribe link goes to the browser and is never requested by the app`() = runTest {
        MailDatabase(directory.root.toPath().resolve("unsubscribe-https.sqlite")).use { database ->
            val manager = manager(database)
            val link = java.net.URI("https://example.org/unsubscribe?id=1")
            val repository = FakeLiveMailRepository().apply { unsubscribe = HttpsUnsubscribeUri(link) }
            val opened = java.util.concurrent.CopyOnWriteArrayList<java.net.URI>()
            val testSubject = LiveMailViewModel(manager, repository, backgroundScope, linkOpener = { opened += it })
            val account = manager.findAll().single().id
            testSubject.event(LiveMailEvent.OpenAccount(account))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenFolder(repository.folder))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenMessage(repository.summary.id))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.Unsubscribe)
            while (opened.isEmpty()) kotlinx.coroutines.delay(10)
            assertThat(opened.toList()).isEqualTo(listOf(link))
            assertThat(repository.composed).isEqualTo(emptyList())
            assertThat(testSubject.state.value.composeRequest).isNull()
        }
    }

    @Test
    fun `a failed browser hand-off shows a notice`() = runTest {
        MailDatabase(directory.root.toPath().resolve("unsubscribe-fail.sqlite")).use { database ->
            val manager = manager(database)
            val repository = FakeLiveMailRepository().apply {
                unsubscribe = HttpsUnsubscribeUri(java.net.URI("https://example.org/u"))
            }
            val testSubject = LiveMailViewModel(
                manager,
                repository,
                backgroundScope,
                linkOpener = { throw java.io.IOException("no browser") },
            )
            val account = manager.findAll().single().id
            testSubject.event(LiveMailEvent.OpenAccount(account))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenFolder(repository.folder))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenMessage(repository.summary.id))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.Unsubscribe)
            val notice = testSubject.state.first { it.notice != null }.notice
            assertThat(notice).isEqualTo("The unsubscribe link could not be opened.")
        }
    }

    @Test
    fun `a message of the Drafts folder opens in the composer`() = runTest {
        MailDatabase(directory.root.toPath().resolve("drafts.sqlite")).use { database ->
            val manager = manager(database)
            val repository = FakeLiveMailRepository().apply { draftsFolder = folder.id }
            val testSubject = LiveMailViewModel(manager, repository, backgroundScope)
            val account = manager.findAll().single().id
            testSubject.event(LiveMailEvent.OpenAccount(account))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenFolder(repository.folder))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenMessage(repository.summary.id))
            testSubject.state.first { !it.busy && it.composeRequest != null }
            assertThat(repository.lastMode).isEqualTo(ResponseMode.EDIT_DRAFT)
            assertThat(testSubject.state.value.composeRequest).isEqualTo(ComposeRequest(account, "response-draft"))
        }
    }

    @Test
    fun `folder search finds cached body offline retains query on back and clears across folders`() = runTest {
        MailDatabase(directory.root.toPath().resolve("search.sqlite")).use { database ->
            val manager = manager(database)
            val repository = FakeLiveMailRepository()
            val testSubject = LiveMailViewModel(manager, repository, backgroundScope)
            testSubject.event(LiveMailEvent.OpenAccount(manager.findAll().single().id))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenFolder(repository.folder))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.Search("BODY"))
            testSubject.state.first { !it.busy }
            assertThat(testSubject.state.value.messages).isEqualTo(listOf(repository.summary))
            testSubject.event(LiveMailEvent.OpenMessage(repository.summary.id))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.Back)
            assertThat(testSubject.state.value.query).isEqualTo("BODY")
            testSubject.event(LiveMailEvent.Search("absent"))
            testSubject.state.first { !it.busy }
            assertThat(testSubject.state.value.messages).isEqualTo(emptyList())
            testSubject.event(LiveMailEvent.Search(""))
            testSubject.state.first { !it.busy }
            assertThat(testSubject.state.value.messages).isEqualTo(listOf(repository.summary))
            testSubject.event(LiveMailEvent.Back)
            assertThat(testSubject.state.value.query).isEqualTo("")
            assertThat(repository.refreshes).isEqualTo(0)
            assertThat(LiveMailEvent.Search("private words").toString()).isEqualTo("Search(redacted)")
        }
    }

    @Test
    fun `opening a thread scopes the list to it and back returns to the folder`() = runTest {
        MailDatabase(directory.root.toPath().resolve("thread.sqlite")).use { database ->
            val manager = manager(database)
            val repository = FakeLiveMailRepository().apply { summary = summary.copy(threadRoot = 7L) }
            val testSubject = LiveMailViewModel(manager, repository, backgroundScope)
            testSubject.event(LiveMailEvent.OpenAccount(manager.findAll().single().id))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenFolder(repository.folder))
            testSubject.state.first { !it.busy }

            assertThat(runCatching { testSubject.event(LiveMailEvent.OpenThread(99L)) }.isFailure).isTrue()
            testSubject.event(LiveMailEvent.OpenThread(7L))
            assertThat(testSubject.state.value.thread).isEqualTo(7L)
            testSubject.event(LiveMailEvent.Back)
            assertThat(testSubject.state.value.thread).isNull()
            assertThat(testSubject.state.value.folder).isEqualTo(repository.folder)
            testSubject.event(LiveMailEvent.OpenThread(7L))
            testSubject.event(LiveMailEvent.OpenFolder(repository.folder))
            testSubject.state.first { !it.busy }
            assertThat(testSubject.state.value.thread).isNull()
        }
    }

    @Test
    fun `account search keeps duplicate UIDs scoped and opens actions in the result folder`() = runTest {
        MailDatabase(directory.root.toPath().resolve("account-search.sqlite")).use { database ->
            val manager = manager(database)
            val repository = FakeLiveMailRepository().apply { includeArchive = true }
            val testSubject = LiveMailViewModel(manager, repository, backgroundScope)
            val account = manager.findAll().single().id
            testSubject.event(LiveMailEvent.OpenAccount(account))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenFolder(repository.folder))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.Search("cached"))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.SearchScope(CachedSearchScope.ACCOUNT))
            testSubject.state.first { !it.busy }
            val hits = testSubject.state.value.searchHits
            assertThat(hits.map { it.message.id }).isEqualTo(listOf("1", "1"))
            assertThat(hits.map { it.folder.id }).isEqualTo(listOf("Archive", "INBOX"))
            val archiveHit = hits.single { it.folder.id == "Archive" }
            val foreignHit = archiveHit.copy(account = AccountIdFactory.create())
            assertThat(
                runCatching {
                    testSubject.event(LiveMailEvent.OpenSearchResult(foreignHit))
                }.isFailure,
            ).isTrue()
            testSubject.event(LiveMailEvent.OpenSearchResult(archiveHit))
            testSubject.state.first { !it.busy }
            assertThat(testSubject.state.value.folder?.id).isEqualTo("Archive")
            assertThat(testSubject.state.value.content?.body).isEqualTo("Archive cached body")
            testSubject.event(LiveMailEvent.ChangeFlag(Flag.SEEN, true))
            assertThat(testSubject.flushForClose()).isTrue()
            assertThat(repository.lastFlagFolder).isEqualTo("Archive")
            testSubject.event(LiveMailEvent.Back)
            assertThat(testSubject.state.value.folder).isEqualTo(repository.folder)
            assertThat(testSubject.state.value.searchAllFolders).isTrue()
            assertThat(testSubject.state.value.query).isEqualTo("cached")
            assertThat(testSubject.state.value.searchHits.size).isEqualTo(2)
            testSubject.event(LiveMailEvent.SearchScope(CachedSearchScope.FOLDER))
            testSubject.state.first { !it.busy }
            assertThat(testSubject.state.value.searchHits).isEqualTo(emptyList())
            assertThat(testSubject.state.value.messages.size).isEqualTo(1)
            assertThat(repository.refreshes).isEqualTo(0)
        }
    }

    @Test
    fun `unified search routes identical folder UIDs to the selected account and restores origin`() = runTest {
        MailDatabase(directory.root.toPath().resolve("unified-search.sqlite")).use { database ->
            val manager = manager(database)
            val origin = manager.findAll().single()
            val other = origin.copy(id = AccountIdFactory.create(), credentialKey = UUID.randomUUID().toString())
            manager.createWithPasswords(other, AccountPasswords("fixture", "fixture"))
            val repository = FakeLiveMailRepository().apply { separateAccount = other.id }
            val testSubject = LiveMailViewModel(manager, repository, backgroundScope)
            testSubject.event(LiveMailEvent.OpenAccount(origin.id))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenFolder(repository.folder))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.SearchScope(CachedSearchScope.ALL_ACCOUNTS))
            testSubject.state.first { !it.busy }
            val hits = testSubject.state.value.searchHits
            assertThat(hits.map { it.account }).isEqualTo(listOf(origin.id, other.id))
            assertThat(hits.map { it.message.id }).isEqualTo(listOf("1", "1"))
            testSubject.event(LiveMailEvent.OpenSearchResult(hits.last()))
            testSubject.state.first { !it.busy }
            assertThat(testSubject.state.value.account).isEqualTo(other.id)
            assertThat(testSubject.state.value.content?.body).isEqualTo("Other account cached body")
            testSubject.event(LiveMailEvent.ChangeFlag(Flag.FLAGGED, true))
            assertThat(testSubject.flushForClose()).isTrue()
            assertThat(repository.lastFlagAccount).isEqualTo(other.id)
            testSubject.event(LiveMailEvent.Respond(ResponseMode.REPLY))
            assertThat(testSubject.flushForClose()).isTrue()
            assertThat(repository.lastResponseAccount).isEqualTo(other.id)
            assertThat(testSubject.state.value.composeRequest?.account).isEqualTo(other.id)
            testSubject.event(LiveMailEvent.Back)
            testSubject.state.first { !it.busy }
            assertThat(testSubject.state.value.account).isEqualTo(origin.id)
            assertThat(testSubject.state.value.folder).isEqualTo(repository.folder)
            assertThat(testSubject.state.value.searchScope).isEqualTo(CachedSearchScope.ALL_ACCOUNTS)
            assertThat(testSubject.state.value.searchHits.size).isEqualTo(2)
            assertThat(repository.refreshes).isEqualTo(0)
        }
    }

    private fun TestScope.openReader(
        database: MailDatabase,
        repository: FakeLiveMailRepository,
    ): Pair<LiveMailViewModel, UtAccountManager> {
        val accounts = manager(database)
        val testSubject = LiveMailViewModel(accounts, repository, backgroundScope)
        testSubject.event(LiveMailEvent.OpenAccount(accounts.findAll().single().id, folder = repository.folder))
        return testSubject to accounts
    }

    @Test
    fun `delete archive and move of the open message each file it with the matching target`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val repository = FakeLiveMailRepository().apply {
                includeArchive = true
                roleTargets = mapOf(RefileKind.DELETE to "Trash", RefileKind.ARCHIVE to "Archive")
            }
            repository.extraFolders = listOf(MailFolder("Trash", "Trash"), MailFolder("Projects", "Projects"))
            val (testSubject, accounts) = openReader(database, repository)
            testSubject.state.first { !it.busy }

            suspend fun reopenAndRefile(event: LiveMailEvent.RefileOpen): LiveMailState {
                testSubject.event(LiveMailEvent.OpenMessage("1"))
                testSubject.state.first { !it.busy && it.content != null }
                testSubject.event(event)
                return testSubject.state.first { !it.busy && it.content == null && it.notice != null }
            }

            reopenAndRefile(LiveMailEvent.RefileOpen(RefileKind.DELETE))
            reopenAndRefile(LiveMailEvent.RefileOpen(RefileKind.ARCHIVE))
            val moved = reopenAndRefile(LiveMailEvent.RefileOpen(RefileKind.MOVE, "Projects"))

            val account = accounts.findAll().single().id
            val key = MailMessageKey(account, "INBOX", "1")
            assertThat(repository.refiled).isEqualTo(
                listOf(
                    Triple(listOf(key), "Trash", RefileKind.DELETE),
                    Triple(listOf(key), "Archive", RefileKind.ARCHIVE),
                    Triple(listOf(key), "Projects", RefileKind.MOVE),
                ),
            )
            assertThat(moved.folder).isEqualTo(repository.folder)
            assertThat(moved.notice).isEqualTo("Moved 1 message.")
        }
    }

    @Test
    fun `a message cannot be filed into the folder it is in or an unknown folder`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val repository = FakeLiveMailRepository().apply { includeArchive = true }
            val (testSubject, _) = openReader(database, repository)
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenMessage("1"))
            testSubject.state.first { !it.busy && it.content != null }

            testSubject.event(LiveMailEvent.RefileOpen(RefileKind.MOVE, "INBOX"))
            testSubject.event(LiveMailEvent.RefileOpen(RefileKind.MOVE, "Nowhere"))
            testSubject.event(LiveMailEvent.RefileOpen(RefileKind.ARCHIVE))
            testSubject.event(LiveMailEvent.RefileOpen(RefileKind.DELETE))

            assertThat(repository.refiled).isEqualTo(emptyList())
            assertThat(testSubject.state.value.content != null).isEqualTo(true)
        }
    }

    @Test
    fun `an automatic check shows new mail and leaves the open message alone`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = manager(database)
            val repository = FakeLiveMailRepository()
            val checked = MutableSharedFlow<AccountId>(replay = 1)
            val testSubject = LiveMailViewModel(manager, repository, backgroundScope, mailChecked = checked)
            testSubject.event(LiveMailEvent.OpenAccount(manager.findAll().single().id))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenFolder(repository.folder))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenMessage("1"))
            val reading = testSubject.state.first { !it.busy && it.content != null }
            repository.summary = repository.summary.copy(subject = "Arrived while reading")

            checked.emit(manager.findAll().single().id)
            val shown = testSubject.state.first { it.messages.single().subject == "Arrived while reading" }

            assertThat(shown.content).isEqualTo(reading.content)
            assertThat(shown.notice).isEqualTo(reading.notice)
            assertThat(repository.refreshes).isEqualTo(0)
        }
    }

    @Test
    fun `an automatic check does not move search results`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = manager(database)
            val repository = FakeLiveMailRepository()
            val checked = MutableSharedFlow<AccountId>(replay = 1)
            val testSubject = LiveMailViewModel(manager, repository, backgroundScope, mailChecked = checked)
            testSubject.event(LiveMailEvent.OpenAccount(manager.findAll().single().id))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.OpenFolder(repository.folder))
            testSubject.state.first { !it.busy }
            testSubject.event(LiveMailEvent.Search("Fixture"))
            val searching = testSubject.state.first { !it.busy && it.query == "Fixture" }
            repository.summary = repository.summary.copy(subject = "Fixture changed")

            checked.emit(manager.findAll().single().id)
            // A reload would read the cache on a real thread, so give one the chance to happen.
            withContext(Dispatchers.Default) { delay(RELOAD_CHANCE_MILLIS) }

            assertThat(testSubject.state.value.messages).isEqualTo(searching.messages)
        }
    }

    @Test
    fun `a refusal of an automatic check offers to update the password`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = manager(database)
            val repository = FakeLiveMailRepository()
            val refused = MutableSharedFlow<AccountId>(replay = 1)
            val testSubject = LiveMailViewModel(manager, repository, backgroundScope, mailRefused = refused)
            val account = manager.findAll().single().id
            testSubject.event(LiveMailEvent.OpenAccount(account))
            testSubject.state.first { !it.busy }

            refused.emit(account)
            val prompted = testSubject.state.first { it.passwordRejected != null }

            assertThat(prompted.passwordRejected).isEqualTo(account)
            assertThat(repository.refreshes).isEqualTo(0)
        }
    }

    private fun manager(database: MailDatabase): UtAccountManager {
        val settings = ServerSettings(
            "imap",
            "localhost",
            993,
            ConnectionSecurity.SSL_TLS_REQUIRED,
            AuthType.PLAIN,
            "fixture",
            null,
            null,
        )
        return UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore()).apply {
            createWithPasswords(
                UtMailAccount(
                    AccountIdFactory.create(),
                    "Fixture",
                    "fixture@example.invalid",
                    settings,
                    settings.copy(type = "smtp", port = 465),
                    UUID.randomUUID().toString(),
                ),
                AccountPasswords("fixture", "fixture"),
            )
        }
    }
}

internal class FakeLiveMailRepository : LiveMailRepository {
    val folder = MailFolder("INBOX", "Inbox")
    var summary = MailSummary("1", "Fixture", "Sender", true)
    var lastResponseAccount: AccountId? = null
    var lastFlagAccount: AccountId? = null
    var separateAccount: AccountId? = null
    var responses = 0
    var lastMode: ResponseMode? = null
    var draftsFolder: String? = null
    var unsubscribe: UnsubscribeUri? = null
    val composed = mutableListOf<ResponseSeed>()
    override fun composeDraft(account: AccountId, seed: ResponseSeed): String {
        composed += seed
        return "unsubscribe-draft"
    }
    override fun editableDraftsFolder(account: AccountId) = draftsFolder
    override fun respond(account: AccountId, folder: String, uid: String, mode: ResponseMode): String {
        lastResponseAccount = account
        lastMode = mode
        responses++
        return "response-draft"
    }
    var failFlag = false
    var pending = 0
    override fun pendingFlags(account: AccountId) = pending
    override fun discardFlags(account: AccountId) {
        pending = 0
    }
    override fun changeFlag(account: AccountId, folder: String, uid: String, flag: Flag, value: Boolean) {
        lastFlagAccount = account
        lastFlagFolder = folder
        if (failFlag) error("Synthetic local write failure")
        summary = if (flag == Flag.SEEN) summary.copy(unread = !value) else summary.copy(starred = value)
        pending++
    }
    var includeArchive = false
    var roleTargets: Map<RefileKind, String> = emptyMap()
    var extraFolders: List<MailFolder> = emptyList()
    val refiled = mutableListOf<Triple<List<MailMessageKey>, String, RefileKind>>()
    override fun refileTarget(account: AccountId, kind: RefileKind): String? = roleTargets[kind]
    override fun refile(
        keys: List<MailMessageKey>,
        target: String,
        operation: MailOperation,
        kind: RefileKind,
    ): RefileResult {
        refiled += Triple(keys, target, kind)
        return RefileResult(moved = keys.size)
    }
    var lastFlagFolder: String? = null
    var refreshes = 0
    var startupRefreshes = 0
    override fun refreshStartup(account: AccountId, operation: MailOperation) {
        startupRefreshes++
    }
    val neverCheckedFolders = mutableSetOf<String>()
    override fun neverChecked(account: AccountId, folder: String) = folder in neverCheckedFolders
    private var downloaded = false
    override fun folders(account: AccountId) =
        (if (includeArchive) listOf(folder, MailFolder("Archive", "Archive")) else listOf(folder)) + extraFolders
    override fun messages(account: AccountId, folder: String) =
        listOf(if (folder == "Archive") summary.copy(subject = "Archived") else summary)
    override fun content(
        account: AccountId,
        folder: String,
        uid: String,
    ) = MailContent(
        messages(account, folder).single(),
        when {
            account == separateAccount -> "Other account cached body"
            folder == "Archive" -> "Archive cached body"
            else -> "Cached body"
        },
        downloaded,
        unsubscribe = unsubscribe,
    )
    override fun refresh(account: AccountId, folder: String?) {
        refreshes++
        error("sensitive-server-response")
    }
    var serverSearchable = true
    var failServerSearch = false
    val serverSearches = mutableListOf<String>()
    override fun canSearchOnServer(account: AccountId) = serverSearchable
    override fun searchOnServer(account: AccountId, folder: String, query: String, operation: MailOperation) {
        serverSearches += "$folder:$query"
        if (failServerSearch) error("sensitive-server-response")
    }
    override fun download(account: AccountId, folder: String, uid: String) {
        downloaded = true
    }
}
