package net.thunderbird.app.ubuntutouch

import java.nio.file.Path
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * App-lifetime owner of the Content Hub import connection and the share-in handler. Unlike the per-screen models it
 * must exist before any screen so a share that launches the app is not lost. The connection opens on first use.
 */
internal class ContentImportRuntime(
    appId: String,
    importRoots: List<Path>,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val factory: (onShare: (String) -> Unit) -> DbusContentImportBroker = { onShare ->
        DbusContentImportBroker(appId, importRoots, onShare)
    },
) : AutoCloseable {
    val inbox = ContentShareInbox()
    val importer = ContentImporter(::broker)
    private var current: DbusContentImportBroker? = null

    /** Opens the connection and registers the handler; call on IO. Failure leaves the app usable without sharing. */
    fun start() {
        runCatching { broker() }
    }

    @Synchronized
    private fun broker(): DbusContentImportBroker = current ?: factory(::shared).also { current = it }

    private fun shared(path: String) {
        scope.launch { runCatching { inbox.offer(importer.receive(path)) } }
    }

    override fun close() {
        scope.cancel()
        current?.close()
    }
}

/** Where the hub copies incoming files for this click package: `<cache>/<package>/HubIncoming`. */
internal fun contentHubIncomingRoots(appId: String): List<Path> {
    val cache = System.getenv("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() }?.let(Path::of)
        ?.takeIf { it.isAbsolute } ?: Path.of(System.getProperty("user.home"), ".cache")
    return listOf(cache.resolve(appId.substringBefore('_')).resolve("HubIncoming"))
}
