package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import com.sun.security.auth.module.UnixSystem
import java.util.concurrent.TimeUnit
import net.thunderbird.feature.account.AccountIdFactory
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.types.Variant
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The running-instance handoff, the call lomiri-app-launch makes, against a real private bus. */
class DbusApplicationServiceTest {
    @get:Rule val directory = TemporaryFolder()

    private val appId = "mail-demo.thomasredstone_mail-demo_0.1.90"

    @Test
    fun `the object path follows lomiri's escaping of the app id`() {
        assertThat(applicationObjectPath(appId))
            .isEqualTo("/mail_2ddemo_2ethomasredstone_5fmail_2ddemo_5f0_2e1_2e90")
    }

    @Test
    fun `an Open call to the running app reaches the link inbox`() = onPrivateBus { address ->
        val inbox = AppLinkInbox()
        val account = AccountIdFactory.create()
        DbusApplicationService(appId, inbox) { connect(address) }.use { service ->
            connect(address).use { launcher ->
                val remote = launcher.getRemoteObject(
                    service.busName,
                    applicationObjectPath(appId),
                    FreedesktopApplication::class.java,
                )
                remote.open(
                    listOf("mailto:a@example.test?subject=Hi", "mail-demo://outbox/$account", "https://example.test"),
                    emptyMap<String, Variant<*>>(),
                )
            }
        }
        val taken = inbox.take()
        assertThat(taken.size).isEqualTo(2)
        assertThat(taken[0]).isEqualTo(AppLink.Compose(ResponseSeed(to = "a@example.test", subject = "Hi")))
        assertThat(taken[1]).isEqualTo(AppLink.Outbox(account))
    }

    private fun onPrivateBus(block: (String) -> Unit) {
        val socket = directory.root.toPath().resolve("bus")
        val daemon = ProcessBuilder(
            "dbus-daemon",
            "--session",
            "--nofork",
            "--print-address=1",
            "--address=unix:path=$socket",
        ).redirectError(directory.newFile("daemon.log")).start()
        try {
            val address = checkNotNull(daemon.inputStream.bufferedReader().readLine())
            assertThat(address).isNotNull()
            block(address)
        } finally {
            daemon.destroy()
            if (!daemon.waitFor(5, TimeUnit.SECONDS)) daemon.destroyForcibly()
        }
    }

    private fun connect(address: String): DBusConnection {
        val builder = DBusConnectionBuilder.forAddress(address).withShared(false)
        builder.transportConfig().configureSasl().withSaslUid(UnixSystem().uid)
        return builder.build()
    }
}
