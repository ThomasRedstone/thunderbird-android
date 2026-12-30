package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import com.fsck.k9.mail.ConnectionSecurity
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import net.thunderbird.components.core.logging.testing.TestLogger
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UtSharedSyncLockTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `an operation waiting behind another on the same account can be cancelled`() {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use<MailDatabase, Unit> { database ->
            val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
            val settings = fixtureImap("localhost", 993, ConnectionSecurity.SSL_TLS_REQUIRED)
            val account = fixtureAccount(manager, "Fixture", settings)
            val stores = UtMessageStoreProvider(directory.root.toPath(), TestLogger())
            val engine = fixtureEngine(manager, stores, database, JvmTrustedSocketFactory())
            val waiter = Executors.newSingleThreadExecutor()
            try {
                val holder = engine.begin(account.id)
                val operation = MailOperation()
                val waiting = waiter.submit(Callable { engine.begin(account.id, operation).close() })
                Thread.sleep(SETTLE_MILLIS)
                operation.close()
                val failure = runCatching { waiting.get(WAIT_SECONDS, TimeUnit.SECONDS) }.exceptionOrNull()
                holder.close()
                assertThat((failure as? ExecutionException)?.cause)
                    .isNotNull()
                    .isInstanceOf<MailOperationCancelledException>()
            } finally {
                waiter.shutdown()
                check(waiter.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS))
                engine.close()
                stores.close()
            }
        }
    }

    private companion object {
        const val SETTLE_MILLIS = 300L
        const val WAIT_SECONDS = 5L
    }
}
