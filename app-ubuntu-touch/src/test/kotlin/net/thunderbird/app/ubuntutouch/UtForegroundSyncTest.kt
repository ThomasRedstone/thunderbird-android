package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import assertk.assertions.isTrue
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.AuthenticationFailedException
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class UtForegroundSyncTest {
    @get:Rule val directory = TemporaryFolder()

    private val id = AccountIdFactory.create()
    private val settingsChanged = MutableStateFlow(0)
    private var interval = 15
    private val checked = mutableListOf<Long>()
    private var onCheck: (MailOperation) -> Unit = {}
    private val signIns = MutableStateFlow(mapOf<AccountId, Any>(id to "first password"))
    private val others = mutableListOf<Long>()

    // How far the wall clock has run past the test scheduler: a system suspend, which monotonic time does not see.
    private var suspended = 0L

    private fun TestScope.foregroundSync(
        checks: UtInboxChecks = inboxChecks(),
        accounts: List<AccountId> = listOf(id),
        diagnostics: SyncDiagnosticLog = SyncDiagnosticLog.None,
        initiallyForeground: Boolean = true,
    ): UtForegroundSync {
        val dispatcher = StandardTestDispatcher(testScheduler)
        return UtForegroundSync(
            scope = CoroutineScope(dispatcher),
            accounts = MutableStateFlow(accounts),
            settingsChanged = settingsChanged,
            account = { folderDefaultsAccount(it).copy(automaticCheckIntervalMinutes = interval) },
            checks = checks,
            check = { account, operation ->
                if (account == id) {
                    checked += testScheduler.currentTime / MINUTE
                    onCheck(operation)
                } else {
                    others += testScheduler.currentTime / MINUTE
                }
            },
            io = dispatcher,
            now = { EPOCH + testScheduler.currentTime + suspended },
            signIns = signIns,
            diagnostics = diagnostics,
            residentBytes = { 300L * 1024 * 1024 },
            initiallyForeground = initiallyForeground,
        )
    }

    private fun refusePassword() {
        onCheck = { throw AuthenticationFailedException("rejected") }
    }

    private fun TestScope.refusals(checks: UtInboxChecks): List<AccountId> {
        val refused = mutableListOf<AccountId>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { checks.automaticRefusals.toList(refused) }
        return refused
    }

    private fun TestScope.inboxChecks() = UtInboxChecks { EPOCH + testScheduler.currentTime + suspended }

    private fun TestScope.wait(minutes: Int) {
        advanceTimeBy(minutes * MINUTE)
        runCurrent()
    }

    @Test
    fun `checks at launch and then on the account interval`() = runTest {
        foregroundSync().use {
            runCurrent()
            assertThat(checked).containsExactly(0L)
            wait(30)
            assertThat(checked).containsExactly(0L, 15L, 30L)
        }
    }

    @Test
    fun `no checks in the background, and a stale account is checked at once on return`() = runTest {
        foregroundSync().use { testSubject ->
            runCurrent()
            testSubject.background()
            wait(60)
            assertThat(checked).containsExactly(0L)
            testSubject.foreground()
            runCurrent()
            assertThat(checked).containsExactly(0L, 60L)
        }
    }

    @Test
    fun `a return once the interval has passed since the last check checks at once, then on the interval`() = runTest {
        foregroundSync().use { testSubject ->
            runCurrent()
            wait(5)
            testSubject.background()
            wait(12)

            testSubject.foreground()
            runCurrent()
            wait(15)

            assertThat(checked).containsExactly(0L, 17L, 32L)
        }
    }

    @Test
    fun `an app started in the background, behind a dark screen, checks only once it is in the foreground`() = runTest {
        foregroundSync(initiallyForeground = false).use { testSubject ->
            wait(60)
            assertThat(checked).containsExactly()

            testSubject.foreground()
            runCurrent()

            assertThat(checked).containsExactly(60L)
        }
    }

    @Test
    fun `a quick return does not check again until the interval is due`() = runTest {
        foregroundSync().use { testSubject ->
            runCurrent()
            testSubject.background()
            wait(1)
            testSubject.foreground()
            runCurrent()
            assertThat(checked).containsExactly(0L)
            wait(14)
            assertThat(checked).containsExactly(0L, 15L)
        }
    }

    @Test
    fun `a resume after a suspend checks a stale account at once, and the timer runs from that check`() = runTest {
        foregroundSync().use { testSubject ->
            runCurrent()
            wait(5)
            // An hour asleep: the wall clock moved, the timer's clock did not.
            suspended = 60 * MINUTE
            testSubject.resumed()
            runCurrent()
            assertThat(checked).containsExactly(0L, 5L)
            wait(14)
            assertThat(checked).containsExactly(0L, 5L)
            wait(1)
            assertThat(checked).containsExactly(0L, 5L, 20L)
        }
    }

    @Test
    fun `a resume soon after a check does not check again`() = runTest {
        foregroundSync().use { testSubject ->
            runCurrent()
            // A minute since the last check: under FOREGROUND_STALE_AFTER, as on a quick return.
            suspended = MINUTE
            testSubject.resumed()
            runCurrent()
            assertThat(checked).containsExactly(0L)
        }
    }

    @Test
    fun `a resume in the background starts no check`() = runTest {
        foregroundSync().use { testSubject ->
            runCurrent()
            testSubject.background()
            suspended = 60 * MINUTE
            testSubject.resumed()
            wait(30)
            assertThat(checked).containsExactly(0L)
        }
    }

    @Test
    fun `interval never means no checks`() = runTest {
        interval = 0
        foregroundSync().use { testSubject ->
            wait(60)
            testSubject.background()
            testSubject.foreground()
            wait(60)
            assertThat(checked).containsExactly()
        }
    }

    @Test
    fun `a changed interval takes effect without restarting the app`() = runTest {
        interval = 0
        foregroundSync().use {
            runCurrent()
            interval = 15
            settingsChanged.value++
            runCurrent()
            wait(15)
            assertThat(checked).containsExactly(0L, 15L)
        }
    }

    @Test
    fun `going to the background cancels the check in flight, which is not counted as a failure`() = runTest {
        val checks = inboxChecks()
        var cancelled = false
        foregroundSync(checks).use { testSubject ->
            onCheck = { operation ->
                onCheck = {}
                testSubject.background()
                cancelled = operation.cancellationRequested
                throw IOException("Socket closed")
            }
            runCurrent()
            testSubject.foreground()
            runCurrent()
            assertThat(cancelled).isTrue()
            assertThat(checked).containsExactly(0L, 0L)
            assertThat(checks.lastSuccess(id)).isEqualTo(EPOCH)
        }
    }

    @Test
    fun `a refused password stops the timer, returning to the app included, and is announced once`() = runTest {
        val checks = inboxChecks()
        val refused = refusals(checks)
        refusePassword()
        foregroundSync(checks).use { testSubject ->
            wait(60)
            testSubject.background()
            wait(60)
            testSubject.foreground()
            settingsChanged.value++
            wait(60)
            assertThat(checked).containsExactly(0L)
            assertThat(refused).containsExactly(id)
        }
    }

    @Test
    fun `network and server failures still back off and are not announced`() = runTest {
        val checks = inboxChecks()
        val refused = refusals(checks)
        onCheck = { throw IOException("unreachable") }
        foregroundSync(checks).use {
            wait(15)
            assertThat(checked).containsExactly(0L, 1L, 3L, 7L, 15L)
            assertThat(refused).containsExactly()
        }
    }

    @Test
    fun `updated credentials re-arm the timer at once`() = runTest {
        refusePassword()
        foregroundSync().use {
            wait(60)
            onCheck = {}
            signIns.value = mapOf(id to "second password")
            runCurrent()
            assertThat(checked).containsExactly(0L, 60L)
            wait(15)
            assertThat(checked).containsExactly(0L, 60L, 75L)
        }
    }

    @Test
    fun `credentials updated in the background re-arm for the return`() = runTest {
        refusePassword()
        foregroundSync().use { testSubject ->
            wait(60)
            testSubject.background()
            onCheck = {}
            signIns.value = mapOf(id to "second password")
            runCurrent()
            assertThat(checked).containsExactly(0L)
            testSubject.foreground()
            runCurrent()
            assertThat(checked).containsExactly(0L, 60L)
        }
    }

    @Test
    fun `the same credentials emitted again do not re-arm`() = runTest {
        refusePassword()
        foregroundSync().use {
            wait(60)
            signIns.value = mapOf(id to "first password", AccountIdFactory.create() to "another account")
            wait(60)
            assertThat(checked).containsExactly(0L)
        }
    }

    @Test
    fun `a successful refresh by hand re-arms the timer`() = runTest {
        val checks = inboxChecks()
        refusePassword()
        foregroundSync(checks).use {
            wait(60)
            onCheck = {}
            checks.manual(id) {}
            runCurrent()
            assertThat(checked).containsExactly(0L)
            wait(15)
            assertThat(checked).containsExactly(0L, 75L)
        }
    }

    @Test
    fun `a refresh by hand that is refused or cannot connect leaves the timer stopped`() = runTest {
        val checks = inboxChecks()
        val refused = refusals(checks)
        refusePassword()
        foregroundSync(checks).use {
            wait(60)
            runCatching { checks.manual(id) { throw AuthenticationFailedException("still wrong") } }
            wait(30)
            runCatching { checks.manual(id) { throw IOException("unreachable") } }
            wait(30)
            assertThat(checked).containsExactly(0L)
            assertThat(refused).containsExactly(id)
        }
    }

    @Test
    fun `a refused refresh by hand stops a running timer`() = runTest {
        val checks = inboxChecks()
        foregroundSync(checks).use {
            runCurrent()
            runCatching { checks.manual(id) { throw AuthenticationFailedException("rejected") } }
            wait(60)
            assertThat(checked).containsExactly(0L)
        }
    }

    @Test
    fun `a restarted app tries again`() = runTest {
        refusePassword()
        foregroundSync().use { wait(30) }
        foregroundSync().use { wait(30) }
        assertThat(checked).containsExactly(0L, 30L)
    }

    @Test
    fun `one account stopping leaves the other account's timer alone`() = runTest {
        val other = AccountIdFactory.create()
        val checks = inboxChecks()
        foregroundSync(checks, accounts = listOf(id, other)).use {
            runCurrent()
            wait(10)
            runCatching { checks.manual(id) { throw AuthenticationFailedException("rejected") } }
            wait(20)
            assertThat(checked).containsExactly(0L)
            assertThat(others).containsExactly(0L, 15L, 30L)
        }
    }

    @Test
    fun `a refusal of the old credentials arriving after the update does not stop the account`() = runTest {
        onCheck = {
            onCheck = {}
            signIns.value = mapOf(id to "second password")
            testScheduler.runCurrent()
            throw AuthenticationFailedException("old password")
        }
        foregroundSync().use {
            wait(30)
            assertThat(checked).containsExactly(0L, 15L, 30L)
        }
    }

    @Test
    fun `a saved password re-arms and another account edit does not`() = runTest {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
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
                id,
                "Fixture",
                "fixture@example.invalid",
                server,
                server.copy(type = "smtp", port = 465),
                UUID.randomUUID().toString(),
            )
            manager.createWithPasswords(account, AccountPasswords("old-fixture", "old-fixture"))
            suspend fun signIn() = manager.signIns().first().getValue(id)
            val original = signIn()

            manager.updateSync(id) { it.copy(displayName = "Renamed") }
            assertThat(signIn()).isEqualTo(original)

            manager.replacePasswords(id, AccountPasswords("new-fixture", "new-fixture"))
            assertThat(signIn()).isNotEqualTo(original)
        }
    }

    @Test
    fun `a check that finds the account already stopped does not log in`() = runTest {
        val checks = inboxChecks()
        runCatching { checks.manual(id) { throw AuthenticationFailedException("rejected") } }
        var runs = 0
        checks.automatic(id) { runs++ }
        assertThat(runs).isEqualTo(0)
    }

    @Test
    fun `a stop the user already saw by hand is not announced again`() = runTest {
        val checks = inboxChecks()
        val refused = refusals(checks)
        runCatching {
            checks.automatic(id) {
                runCatching { checks.manual(id) { throw AuthenticationFailedException("by hand") } }
                throw AuthenticationFailedException("by the timer")
            }
        }
        assertThat(refused).containsExactly()
    }

    @Test
    fun `every timer change and every check is logged, by account number and without content`() = runTest {
        val file = directory.root.toPath().resolve("sync-diagnostics.log")
        val other = AccountIdFactory.create()
        foregroundSync(accounts = listOf(other, id), diagnostics = SyncDiagnosticLog(file)).use { testSubject ->
            runCurrent()
            testSubject.background()
            runCurrent()
            wait(60)
            onCheck = { throw IOException("unreachable") }
            testSubject.foreground()
            runCurrent()
            refusePassword()
            wait(1)
        }
        val entries = Files.readAllLines(file).map { it.substringAfter(' ').replace(Regex(" ms=\\d+"), " ms=N") }
        val mine = entries.filter { " acct=2" in it }
        assertThat(mine).containsExactly(
            "check-timer state=armed acct=2 period=15m",
            "check phase=start acct=2",
            "check phase=end acct=2 outcome=ok ms=N rss=300MiB",
            "check-timer state=cancelled acct=2 reason=background",
            "check-timer state=armed acct=2 period=15m",
            "check phase=start acct=2",
            "check phase=end acct=2 outcome=failed error=IOException ms=N rss=300MiB",
            "check phase=start acct=2",
            "check phase=end acct=2 outcome=failed error=AuthenticationFailedException ms=N rss=300MiB",
            "check-timer state=cancelled acct=2 reason=stopped",
        )
        assertThat(entries.filter { " acct=1" in it }).contains("check-timer state=cancelled acct=1 reason=background")
        assertThat(Files.readString(file)).doesNotContain(id.toString())
    }

    @Test
    fun `an account that checks never says so, and an account stopped at launch says it has no timer`() = runTest {
        val file = directory.root.toPath().resolve("sync-diagnostics.log")
        val checks = inboxChecks()
        runCatching { checks.manual(id) { throw AuthenticationFailedException("rejected") } }
        val other = AccountIdFactory.create()
        interval = 0
        foregroundSync(checks, accounts = listOf(id, other), diagnostics = SyncDiagnosticLog(file)).use {
            runCurrent()
        }
        assertThat(Files.readAllLines(file).map { it.substringAfter(' ') }).containsExactly(
            "check-timer state=none acct=1 reason=stopped",
            "check-timer state=none acct=2 reason=never",
        )
    }

    private companion object {
        // A real clock is far from zero, which is what "never checked" means.
        const val EPOCH = 1_000_000_000L
        const val MINUTE = 60_000L
    }
}
