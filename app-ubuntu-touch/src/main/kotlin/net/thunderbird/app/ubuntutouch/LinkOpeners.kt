package net.thunderbird.app.ubuntutouch

import java.awt.Desktop
import java.io.IOException
import java.net.URI
import org.freedesktop.dbus.exceptions.DBusException
import org.freedesktop.dbus.exceptions.DBusExecutionException

/** Hands a link to Lomiri's URL dispatcher, which opens it in the user's browser. */
internal class LomiriLinkOpener(private val dispatch: (String) -> Unit = ::dispatchLomiriUrl) : LinkOpener {
    override fun open(uri: URI) {
        try {
            dispatch(uri.toASCIIString())
        } catch (e: DBusExecutionException) {
            throw IOException("Link was not dispatched", e)
        } catch (e: DBusException) {
            throw IOException("Link was not dispatched", e)
        }
    }
}

internal class DesktopLinkOpener(private val browse: (URI) -> Unit = { Desktop.getDesktop().browse(it) }) : LinkOpener {
    override fun open(uri: URI) {
        try {
            browse(uri)
        } catch (e: UnsupportedOperationException) {
            throw IOException("No desktop browser", e)
        } catch (e: SecurityException) {
            throw IOException("No desktop browser", e)
        }
    }
}
