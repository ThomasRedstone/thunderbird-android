package net.thunderbird.app.ubuntutouch

import com.sun.security.auth.module.UnixSystem
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.DBusMemberName
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusInterface

@DBusInterfaceName("com.lomiri.Postal")
internal interface PostalWire : DBusInterface {
    @DBusMemberName("Post")
    fun post(appId: String, notification: String)

    /** Postal takes each tag as its own string argument (signature s, s...), not a string array; one tag per call. */
    @DBusMemberName("ClearPersistent")
    fun clearPersistent(appId: String, tag: String)

    @DBusMemberName("SetCounter")
    fun setCounter(appId: String, count: Int, visible: Boolean)
}

/** Posts through Lomiri's postal service on the session bus. Connects lazily; every call is best effort. */
internal class DbusPostalClient(private val appId: String) : PostalClient, AutoCloseable {
    private var connection: DBusConnection? = null

    @Synchronized
    override fun post(card: PostalCard) {
        wire().post(appId, postalPayload(card))
    }

    @Synchronized
    override fun clear(tags: List<String>) {
        val postal = wire()
        tags.forEach { postal.clearPersistent(appId, it) }
    }

    @Synchronized
    override fun setCounter(count: Int) = wire().setCounter(appId, count, count > 0)

    @Synchronized
    override fun close() {
        connection?.close()
        connection = null
    }

    private fun wire(): PostalWire {
        val bus = connection ?: connect().also { connection = it }
        return bus.getRemoteObject(POSTAL_SERVICE, postalPath(appId), PostalWire::class.java)
    }

    private fun connect(): DBusConnection {
        val builder = DBusConnectionBuilder.forSessionBus().withShared(false)
        builder.transportConfig().configureSasl().withSaslUid(UnixSystem().uid)
        return builder.build()
    }
}

internal const val POSTAL_SERVICE = "com.lomiri.Postal"

/** Object path is the package part of the app id (before the app name), each non-alphanumeric byte as _xx hex. */
internal fun postalPath(appId: String): String {
    val pkg = appId.substringBefore('_')
    require(pkg.isNotEmpty())
    return "/com/lomiri/Postal/" + pkg.map { c ->
        if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9') c.toString() else "_%02x".format(c.code)
    }.joinToString("")
}

/** JSON requires characters below this code point to be escaped. */
private const val FIRST_PRINTABLE = 0x20

/** The UBports push payload shape: a card plus an emblem counter, no sound or vibration unless the user opts in. */
internal fun postalPayload(card: PostalCard): String {
    fun q(text: String) = buildString {
        append('"')
        for (c in text) {
            when {
                c == '"' || c == '\\' -> append('\\').append(c)
                c.code < FIRST_PRINTABLE -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
        }
        append('"')
    }
    val body = if (card.body.isEmpty()) "" else ""","body":${q(card.body)}"""
    val emblem = card.counter?.let { ""","emblem-counter":{"count":$it,"visible":true}""" }.orEmpty()
    val actions = if (card.actions.isEmpty()) "" else ""","actions":[${card.actions.joinToString(",") { q(it) }}]"""
    return """{"notification":{"tag":${q(card.tag)},""" +
        """"card":{"summary":${q(card.summary)}$body,"popup":true,"persist":true$actions}$emblem}}"""
}
