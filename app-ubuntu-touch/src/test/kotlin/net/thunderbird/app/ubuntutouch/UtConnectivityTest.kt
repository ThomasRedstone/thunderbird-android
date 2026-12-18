package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import com.sun.security.auth.module.UnixSystem
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import net.thunderbird.core.android.network.ConnectivityChangeListener
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.types.UInt32
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UtConnectivityTest {
    @get:Rule val directory = TemporaryFolder()

    private class FakeNetworkManager(var state: Long) : NetworkManagerWire {
        override fun state() = UInt32(state)
        override fun isRemote() = false
        override fun getObjectPath() = NETWORK_MANAGER_PATH
    }

    private class Recorder : ConnectivityChangeListener {
        val events = CopyOnWriteArrayList<String>()
        override fun onConnectivityChanged() {
            events += "up"
        }
        override fun onConnectivityLost() {
            events += "lost"
        }
    }

    @Test
    fun `reads the initial state and follows StateChanged signals`() {
        withBus { address ->
            connection(address).use { server ->
                server.exportObject(NETWORK_MANAGER_PATH, FakeNetworkManager(20))
                server.requestBusName(NETWORK_MANAGER_SERVICE)
                val connectivity = UtConnectivity({ connection(address) })
                val recorder = Recorder()
                connectivity.addListener(recorder)
                connectivity.start()
                assertThat(connectivity.isNetworkAvailable()).isFalse()

                server.sendMessage(NetworkManagerWire.StateChanged(NETWORK_MANAGER_PATH, UInt32(70)))
                await { connectivity.isNetworkAvailable() }
                server.sendMessage(NetworkManagerWire.StateChanged(NETWORK_MANAGER_PATH, UInt32(40)))
                await { !connectivity.isNetworkAvailable() }
                assertThat(recorder.events.toList()).isEqualTo(listOf("up", "lost"))

                connectivity.removeListener(recorder)
                server.sendMessage(NetworkManagerWire.StateChanged(NETWORK_MANAGER_PATH, UInt32(60)))
                await { connectivity.isNetworkAvailable() }
                assertThat(recorder.events.size).isEqualTo(2)
                connectivity.stop()
            }
        }
    }

    @Test
    fun `assumes connected when NetworkManager is not on the bus`() {
        withBus { address ->
            val connectivity = UtConnectivity({ connection(address) })
            connectivity.start()
            assertThat(connectivity.isNetworkAvailable()).isTrue()
            connectivity.stop()
        }
    }

    @Test
    fun `assumes connected when the bus cannot be reached`() {
        val connectivity = UtConnectivity({ error("no bus") })
        connectivity.start()
        assertThat(connectivity.isNetworkAvailable()).isTrue()
    }

    @Test
    fun `state mapping`() {
        assertThat(UtConnectivity.isConnectedState(70)).isTrue()
        assertThat(UtConnectivity.isConnectedState(60)).isTrue()
        assertThat(UtConnectivity.isConnectedState(50)).isFalse()
        assertThat(UtConnectivity.isConnectedState(20)).isFalse()
        assertThat(UtConnectivity.isConnectedState(0)).isTrue()
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!condition() && System.nanoTime() < deadline) Thread.sleep(20)
        assertThat(condition()).isTrue()
    }

    private fun withBus(block: (String) -> Unit) {
        val socket = directory.root.toPath().resolve("bus")
        val daemon = ProcessBuilder(
            "dbus-daemon",
            "--session",
            "--nofork",
            "--print-address=1",
            "--address=unix:path=$socket",
        ).redirectError(directory.newFile("daemon.log")).start()
        try {
            block(checkNotNull(daemon.inputStream.bufferedReader().readLine()))
        } finally {
            daemon.destroy()
            if (!daemon.waitFor(5, TimeUnit.SECONDS)) daemon.destroyForcibly()
        }
    }

    private fun connection(address: String): DBusConnection {
        val builder = DBusConnectionBuilder.forAddress(address).withShared(false)
        builder.transportConfig().configureSasl().withSaslUid(UnixSystem().uid)
        return builder.build()
    }
}
