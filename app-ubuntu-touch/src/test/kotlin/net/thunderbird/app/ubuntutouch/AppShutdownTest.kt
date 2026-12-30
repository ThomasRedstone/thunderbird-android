package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Stopping the app with SIGTERM, as stop-running.sh does before an install. */
class AppShutdownTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `SIGTERM saves the composer's unsaved text as a draft, closes the stores and frees the lock`() {
        val text = "typed just before SIGTERM"
        val child = ChildJvm.start(ShutdownComposerMain::class.java.name, listOf(directory.root.path, text))
        val (_, account, draft) = child.awaitLine("READY").split(' ')

        assertThat(child.terminate()).isTrue()
        assertThat(child.stderr).contains("Shutdown: saved 1 of 1 open editor(s)")
        assertThat(child.stderr).contains("Shutdown: stores closed")
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val saved = OutgoingMailStore(database).get(AccountIdFactory.of(account), draft)
            assertThat(saved.state).isEqualTo(OutgoingState.DRAFT)
            assertThat(saved.body).isEqualTo(text)
        }
        val next = InstanceLock.claim(directory.root.toPath())
        assertThat(next).isInstanceOf(InstanceLock.Claim.Acquired::class)
        (next as InstanceLock.Claim.Acquired).lock.close()
    }

    @Test
    fun `an editor that never finishes saving costs only the timeout, the stores still close`() {
        val ui = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val lifecycle = MailWindowLifecycle(ui)
        lifecycle.register({ CompletableDeferred<Boolean>().await() }, {})
        val log = mutableListOf<String>()
        var closed = false
        var released = false
        val testSubject = AppShutdown(
            lifecycle,
            closeStores = { closed = true },
            lock = { released = true },
            log = { log += it },
            saveTimeoutMs = 200,
        )

        testSubject.run()

        assertThat(closed).isTrue()
        assertThat(released).isTrue()
        assertThat(log.first()).contains("not saved within 200 ms")
        ui.cancel()
    }
}
