package net.thunderbird.app.ubuntutouch

import com.sun.security.auth.module.UnixSystem
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.DBusMemberName
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.exceptions.DBusException
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.types.Variant

/** The freedesktop Application interface, the way Lomiri hands a link to an app that is already running. */
@DBusInterfaceName("org.freedesktop.Application")
internal interface FreedesktopApplication : DBusInterface {
    @DBusMemberName("Activate")
    fun activate(platformData: Map<String, Variant<*>>)

    @DBusMemberName("Open")
    fun open(uris: List<String>, platformData: Map<String, Variant<*>>)

    @DBusMemberName("ActivateAction")
    fun activateAction(action: String, parameter: List<Variant<*>>, platformData: Map<String, Variant<*>>)
}

/**
 * Receives links while the app runs. When the url-dispatcher launches an app that is already running, lomiri-app-launch
 * does not start a second process: it looks for the D-Bus connection owned by the app's own process (by PID) and calls
 * `org.freedesktop.Application.Open` on it, at the object path derived from the app id ([applicationObjectPath]). So
 * the service needs only an exported object on any session connection of this process, no well-known name. The calls
 * come from the user's own session; whatever arrives is parsed again by [AppLinkInbox], which opens a draft or a
 * screen and never sends or fetches anything.
 */
internal class DbusApplicationService(
    appId: String,
    private val inbox: AppLinkInbox,
    connect: () -> DBusConnection = ::sessionConnection,
) : AutoCloseable {
    private val path = applicationObjectPath(appId)
    private val connection = connect()

    init {
        try {
            connection.exportObject(path, Handler())
        } catch (failure: DBusException) {
            connection.close()
            throw failure
        }
    }

    /** The connection's unique bus name: how a caller addresses this process (lomiri-app-launch finds it by PID). */
    internal val busName: String get() = connection.uniqueName

    override fun close() = connection.close()

    private inner class Handler : FreedesktopApplication {
        override fun getObjectPath(): String = path

        // The window is brought forward by the launcher's own focus request.
        override fun activate(platformData: Map<String, Variant<*>>) = Unit

        override fun open(uris: List<String>, platformData: Map<String, Variant<*>>) = inbox.offer(uris)

        override fun activateAction(
            action: String,
            parameter: List<Variant<*>>,
            platformData: Map<String, Variant<*>>,
        ) = Unit
    }
}

internal fun sessionConnection(): DBusConnection {
    val builder = DBusConnectionBuilder.forSessionBus().withShared(false)
    builder.transportConfig().configureSasl().withSaslUid(UnixSystem().uid)
    return builder.build()
}

private fun Char.isAsciiLetter() = this in 'a'..'z' || this in 'A'..'Z'

/**
 * The object path lomiri-app-launch calls, from its `app_id_to_dbus_path`: a slash, then the app id with every byte
 * that is not a letter (or a digit after the first character) written as `_` and two-digit hex.
 */
internal fun applicationObjectPath(appId: String): String = buildString {
    append('/')
    appId.forEachIndexed { index, c ->
        if (c.isAsciiLetter() || (c in '0'..'9' && index != 0)) {
            append(c)
        } else {
            append("_%2x".format(c.code))
        }
    }
}
