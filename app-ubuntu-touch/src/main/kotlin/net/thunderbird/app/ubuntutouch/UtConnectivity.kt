package net.thunderbird.app.ubuntutouch

import com.sun.security.auth.module.UnixSystem
import java.util.concurrent.CopyOnWriteArrayList
import net.thunderbird.core.android.network.ConnectivityChangeListener
import net.thunderbird.core.android.network.ConnectivityManager
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusSigHandler

/**
 * [ConnectivityManager] over NetworkManager's `State` / `StateChanged` on the system bus.
 *
 * When NetworkManager or the bus is unavailable the device is reported as connected, so sync is attempted and fails
 * on its own terms rather than being silently suppressed.
 */
internal class UtConnectivity(
    private val connect: () -> DBusConnection = ::systemBusConnection,
) : ConnectivityManager {
    private val listeners = CopyOnWriteArrayList<ConnectivityChangeListener>()
    private val lock = Any()
    private var connection: DBusConnection? = null
    private var subscription: AutoCloseable? = null

    @Volatile private var connected = true

    override fun start() = synchronized(lock) {
        if (connection != null) return@synchronized
        try {
            val bus = connect()
            val manager = bus.getRemoteObject(
                NETWORK_MANAGER_SERVICE,
                NETWORK_MANAGER_PATH,
                NetworkManagerWire::class.java,
            )
            val initial = isConnectedState(manager.state().toLong())
            subscription = bus.addSigHandler(
                NetworkManagerWire.StateChanged::class.java,
                DBusSigHandler<NetworkManagerWire.StateChanged> { onState(it.state.toLong()) },
            )
            connection = bus
            connected = initial
        } catch (_: Exception) {
            // No NetworkManager reachable: stay "connected".
            closeQuietly()
            connected = true
        }
    }

    override fun stop() = synchronized(lock) { closeQuietly() }

    override fun isNetworkAvailable(): Boolean = connected

    override fun addListener(listener: ConnectivityChangeListener) {
        listeners.add(listener)
    }

    override fun removeListener(listener: ConnectivityChangeListener) {
        listeners.remove(listener)
    }

    private fun onState(state: Long) {
        val now = isConnectedState(state)
        val before = connected
        connected = now
        if (now == before) return
        listeners.forEach { if (now) it.onConnectivityChanged() else it.onConnectivityLost() }
    }

    private fun closeQuietly() {
        runCatching { subscription?.close() }
        runCatching { connection?.close() }
        subscription = null
        connection = null
    }

    internal companion object {
        /** UNKNOWN (0) is treated as connected, since NetworkManager has not decided yet. */
        fun isConnectedState(state: Long) =
            state == 0L || state == NM_STATE_CONNECTED_SITE || state == NM_STATE_CONNECTED_GLOBAL
    }
}

private fun systemBusConnection(): DBusConnection {
    val builder = DBusConnectionBuilder.forSystemBus().withShared(false)
    builder.transportConfig().configureSasl().withSaslUid(UnixSystem().uid)
    return builder.build()
}
