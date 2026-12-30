package net.thunderbird.app.ubuntutouch

import androidx.compose.ui.text.input.TextFieldValue
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.thunderbird.app.ubuntutouch.ui.ComposerViewModel
import net.thunderbird.feature.account.AccountIdFactory

/**
 * A child process with the app's shutdown wiring and a composer holding unsaved text: `<data directory> <text>`.
 * One single-threaded dispatcher stands in for the UI thread, as Dispatchers.Main is in the app. Prints
 * `READY <account> <draft>` straight after the last keystroke, well inside the composer's autosave delay, then waits
 * to be stopped.
 */
object ShutdownComposerMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val directory = Path.of(args[0])
        val lock = (InstanceLock.claim(directory) as InstanceLock.Claim.Acquired).lock
        val database = MailDatabase(directory.resolve("mail.sqlite"))
        val ui = CoroutineScope(SupervisorJob() + Executors.newSingleThreadExecutor().asCoroutineDispatcher())
        val lifecycle = MailWindowLifecycle(ui)
        AppShutdown(lifecycle, closeStores = database::close, lock = lock).install()

        val manager = manager(database)
        val store = OutgoingMailStore(database)
        val composer = ComposerViewModel(manager, store, FakeComposerOutbox(store), ui)
        lifecycle.register(composer::flushForClose, composer::flushOnBackground)
        val account = manager.findAll().single().id
        runBlocking {
            composer.event(ComposerEvent.Account(account))
            composer.state.first { !it.busy }
            composer.event(ComposerEvent.New)
            composer.state.first { !it.busy && it.selected != null }
        }
        val draft = checkNotNull(composer.state.value.selected).id
        composer.event(ComposerEvent.Change(ComposeField.BODY, TextFieldValue(args[1])))
        println("READY $account $draft")
        Thread.sleep(Long.MAX_VALUE)
    }

    private fun manager(database: MailDatabase): UtAccountManager {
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
        return UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore()).apply {
            createWithPasswords(
                UtMailAccount(
                    AccountIdFactory.create(),
                    "Fixture",
                    "fixture@example.invalid",
                    server,
                    server.copy(type = "smtp", port = 465),
                    UUID.randomUUID().toString(),
                ),
                AccountPasswords("fixture", "fixture"),
            )
        }
    }
}
