package net.thunderbird.app.ubuntutouch

import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.DBusMemberName
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.UInt32

internal const val NETWORK_MANAGER_SERVICE = "org.freedesktop.NetworkManager"
internal const val NETWORK_MANAGER_PATH = "/org/freedesktop/NetworkManager"

/** NetworkManager `NMState` values that mean the device can reach the internet. */
internal const val NM_STATE_CONNECTED_SITE = 60L
internal const val NM_STATE_CONNECTED_GLOBAL = 70L

/** Subset of the system-bus NetworkManager API: the overall connectivity state and its change signal. */
@DBusInterfaceName("org.freedesktop.NetworkManager")
internal interface NetworkManagerWire : DBusInterface {
    @DBusMemberName("state")
    fun state(): UInt32

    @DBusInterfaceName("org.freedesktop.NetworkManager")
    class StateChanged(path: String, state: UInt32) : DBusSignal(path, state) {
        val state: UInt32 = state
    }
}
