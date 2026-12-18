package net.thunderbird.app.ubuntutouch

import java.net.URI
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.connections.base.AbstractConnectionBase
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.types.UInt32

private const val MAX_ITEMS = 20

/**
 * The import side of the Content Hub wire, and the handler the hub calls when another app shares files with us.
 * Files are only read from [importRoots] (the hub's incoming cache). Blocking calls belong on IO.
 */
@Suppress("TooManyFunctions") // One owner for the Content Hub import wire.
internal class DbusContentImportBroker(
    private val appId: String,
    private val importRoots: List<Path>,
    private val onShare: (String) -> Unit = {},
    connect: () -> DBusConnection = ::contentHubConnection,
    label: () -> String = { Files.readString(Path.of("/proc/self/attr/current")).trim().trimEnd('\u0000') },
) : ContentImportBroker, AutoCloseable {
    private val identity = label()
    private val prefixes = listOf("import", "share").map { contentHubTransferPrefix(appId, identity, it) }
    private val connection = hubCall(connect)
    private val bus = contentHubBus(connection)
    private val closed = AtomicBoolean(false)
    private var selectionOwner: String? = null
    private var selectionType = CONTENT_TYPE_ALL
    private var peers = emptyList<ExportDestination>()

    init {
        hubCall {
            val handlerName = contentHubHandlerName(appId)
            connection.exportObject("/", ShareHandler())
            connection.requestBusName(handlerName)
            hub().registerImportExportHandler(appId, handlerName)
        }
    }

    @Synchronized
    override fun sources(type: String): List<ExportDestination> = hubCall {
        require(isContentHubType(type))
        val owner = owner()
        val reply = hub(owner).knownSourcesForType(type)
        require(reply.size <= MAX_SOURCES)
        val received = reply.mapNotNull(::contentHubDestination)
        require(received.map { it.id }.distinct().size == received.size)
        check(owner() == owner)
        selectionOwner = owner
        selectionType = type
        peers = received.toList()
        peers.toList()
    }

    @Synchronized
    override fun create(source: ExportDestination, type: String): ImportTransferReference = hubCall {
        val owner = checkNotNull(selectionOwner)
        check(source in peers && type == selectionType && owner() == owner)
        val path = hub(owner).createImportFromPeer(source.id, appId, type).path
        check(path.startsWith(prefixes.first()))
        reference(owner, path)
    }

    override fun attach(path: String): ImportTransferReference = hubCall { reference(owner(), path) }

    @Synchronized
    override fun start(reference: ImportTransferReference) = hubCall { transfer(reference).start() }

    @Synchronized
    override fun state(reference: ImportTransferReference): ExportBrokerState = hubCall {
        contentHubState(transfer(reference).state()) ?: throw ContentHubUnavailable()
    }

    @Synchronized
    override fun collect(reference: ImportTransferReference): List<Path> = hubCall {
        val items = transfer(reference).collect()
        require(items.size in 1..MAX_ITEMS)
        items.map { importedFile(contentHubItemUri(it)) }
    }

    @Synchronized
    override fun finish(reference: ImportTransferReference) = hubCall { transfer(reference).finish() }

    @Synchronized
    override fun abort(reference: ImportTransferReference) = hubCall { transfer(reference).abort() }

    override fun close() {
        if (closed.compareAndSet(false, true)) runCatching { connection.close() }
    }

    private fun reference(owner: String, path: String): ImportTransferReference {
        check(prefixes.any { isTransferPath(path, it) } && owner() == owner)
        return ImportTransferReference(owner, path)
    }

    /** A file URI that is a regular, non-symlink file under an allowed root; anything else is refused. */
    private fun importedFile(uri: String): Path {
        val parsed = URI(uri)
        require(parsed.scheme == "file" && parsed.rawAuthority == null && parsed.rawQuery == null)
        require(parsed.rawFragment == null)
        val file = Path.of(parsed)
        require(file.isAbsolute && file.normalize() == file)
        check(Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
        val real = file.toRealPath()
        check(importRoots.any { root -> real.startsWith(root.toRealPath()) && real != root.toRealPath() })
        return real
    }

    private fun owner(): String {
        check(!closed.get())
        if (!bus.NameHasOwner(CONTENT_HUB_SERVICE)) bus.StartServiceByName(CONTENT_HUB_SERVICE, UInt32(0))
        return bus.GetNameOwner(CONTENT_HUB_SERVICE)
    }

    private fun hub(owner: String = owner()): ContentHubImportServiceWire =
        connection.getRemoteObject(owner, "/", ContentHubImportServiceWire::class.java)

    private fun transfer(reference: ImportTransferReference): ContentHubImportTransferWire {
        check(prefixes.any { reference.path.startsWith(it) } && owner() == reference.owner)
        return connection.getRemoteObject(reference.owner, reference.path, ContentHubImportTransferWire::class.java)
    }

    /** Accepts calls only from the hub's current unique owner, then hands the transfer path on. */
    private inner class ShareHandler : ContentHubHandlerWire {
        override fun getObjectPath(): String = "/"

        override fun handleImport(transfer: DBusPath) = accept(transfer)

        override fun handleShare(transfer: DBusPath) = accept(transfer)

        override fun handleExport(transfer: DBusPath) = Unit

        private fun accept(transfer: DBusPath) {
            val sender = AbstractConnectionBase.getCallInfo()?.source
            check(sender != null && sender == owner())
            check(prefixes.any { transfer.path.startsWith(it) })
            onShare(transfer.path)
        }
    }
}

private const val MAX_SOURCES = 1024

private fun isTransferPath(path: String, prefix: String): Boolean =
    path.startsWith(prefix) && path.removePrefix(prefix).let { it.isNotEmpty() && it.all(Char::isDigit) }
