package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import com.sun.security.auth.module.UnixSystem
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.types.Variant
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Self-consistency of the import wire against a real private bus; not verified against a real Content Hub. */
class DbusContentImportBrokerTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `a chosen source hands a file over and the app reads it and finalizes`() = withHub { hub, address, root ->
        val file = root.resolve("incoming one").resolve("report.pdf")
        Files.createDirectories(file.parent)
        Files.write(file, byteArrayOf(1, 2, 3))
        hub.transfer.items = listOf(file)
        hub.transfer.states = mutableListOf(2, 2, 3)
        DbusContentImportBroker(IMPORT_APP, listOf(root), {}, { connection(address) }, { "unconfined" }).use { broker ->
            val importer = ContentImporter({ broker }, pollMs = 5)
            val source = runBlocking { importer.sources("all") }.single()
            val files = runBlocking { importer.import(source) }
            val received = files.single()
            assertThat(received.name).isEqualTo("report.pdf")
            assertThat(received.mimeType).isEqualTo("application/pdf")
            assertThat(received.data.toList()).isEqualTo(listOf<Byte>(1, 2, 3))
            assertThat(hub.arguments).isEqualTo(listOf(source.id, IMPORT_APP, "all"))
            assertThat(hub.registered).isEqualTo(listOf(IMPORT_APP to contentHubHandlerName(IMPORT_APP)))
            assertThat(hub.transfer.log).isEqualTo(listOf("start", "collect", "finalize"))
        }
    }

    @Test
    fun `files outside the incoming cache, links and odd URIs are refused and the transfer is aborted`() =
        withHub { hub, address, root ->
            val outside = directory.newFile("secret.txt").toPath()
            Files.write(outside, byteArrayOf(9))
            val link = root.resolve("link.txt")
            Files.createSymbolicLink(link, outside)
            val real = root.resolve("real.txt")
            Files.write(real, byteArrayOf(1))
            val cases = listOf(
                outside.toUri().toASCIIString(),
                link.toUri().toASCIIString(),
                real.toUri().toASCIIString() + "?x=1",
                "http://example.test/real.txt",
                root.resolve("../secret.txt").toUri().toASCIIString(),
                root.toUri().toASCIIString(),
            )
            DbusContentImportBroker(IMPORT_APP, listOf(root), {}, { connection(address) }, { "unconfined" })
                .use { broker ->
                    val importer = ContentImporter({ broker }, pollMs = 5)
                    val source = runBlocking { importer.sources("all") }.single()
                    cases.forEach { uri ->
                        hub.transfer.rawUris = listOf(uri)
                        hub.transfer.states = mutableListOf(3)
                        hub.transfer.log.clear()
                        assertThat(runCatching { runBlocking { importer.import(source) } }.isFailure).isTrue()
                        assertThat(hub.transfer.log.last()).isEqualTo("abort")
                    }
                    // Control: the same wire accepts a proper file.
                    hub.transfer.rawUris = listOf(real.toUri().toASCIIString())
                    hub.transfer.states = mutableListOf(3)
                    assertThat(runBlocking { importer.import(source) }.size).isEqualTo(1)
                }
        }

    @Test
    fun `a file larger than the cap is refused`() = withHub { hub, address, root ->
        val big = root.resolve("big.bin")
        Files.write(big, ByteArray(65))
        hub.transfer.items = listOf(big)
        hub.transfer.states = mutableListOf(3)
        DbusContentImportBroker(IMPORT_APP, listOf(root), {}, { connection(address) }, { "unconfined" }).use { broker ->
            val importer = ContentImporter({ broker }, maxBytes = 64, pollMs = 5)
            val source = runBlocking { importer.sources("all") }.single()
            assertThat(runCatching { runBlocking { importer.import(source) } }.isFailure).isTrue()
            assertThat(hub.transfer.log.last()).isEqualTo("abort")
        }
    }

    @Test
    fun `a share announced by the hub is accepted but one from another peer or path is not`() =
        withHub { hub, address, _ ->
            val shares = CopyOnWriteArrayList<String>()
            val root = directory.newFolder("cache").toPath()
            DbusContentImportBroker(IMPORT_APP, listOf(root), {
                shares += it
            }, { connection(address) }, { "unconfined" })
                .use { _ ->
                    val handler = contentHubHandlerName(IMPORT_APP)
                    val sharePath = "$IMPORT_PREFIX/share/3"
                    hub.server.getRemoteObject(handler, "/", ContentHubHandlerWire::class.java)
                        .handleShare(DBusPath(sharePath))
                    assertThat(shares.toList()).isEqualTo(listOf(sharePath))

                    assertThat(
                        runCatching {
                            hub.server.getRemoteObject(handler, "/", ContentHubHandlerWire::class.java)
                                .handleShare(DBusPath("$IMPORT_PREFIX/export/3"))
                        }.isFailure,
                    ).isTrue()
                    assertThat(
                        runCatching {
                            hub.server.getRemoteObject(handler, "/", ContentHubHandlerWire::class.java)
                                .handleShare(DBusPath("/transfers/other/share/3"))
                        }.isFailure,
                    ).isTrue()
                    connection(address).use { stranger ->
                        assertThat(
                            runCatching {
                                stranger.getRemoteObject(handler, "/", ContentHubHandlerWire::class.java)
                                    .handleShare(DBusPath(sharePath))
                            }.isFailure,
                        ).isTrue()
                    }
                    assertThat(shares.toList()).isEqualTo(listOf(sharePath))
                }
        }

    @Test
    fun `a receive from the share path reads the shared file`() = withHub { hub, address, root ->
        val file = root.resolve("shared.txt")
        Files.write(file, "hi".toByteArray())
        val shared = ImportTransferFixture("$IMPORT_PREFIX/share/9")
        shared.items = listOf(file)
        hub.server.exportObject(shared.path, shared)
        DbusContentImportBroker(IMPORT_APP, listOf(root), {}, { connection(address) }, { "unconfined" }).use { broker ->
            val importer = ContentImporter({ broker }, pollMs = 5)
            val files = runBlocking { importer.receive("$IMPORT_PREFIX/share/9") }
            assertThat(files.single().mimeType).isEqualTo("text/plain")
            assertThat(runCatching { runBlocking { importer.receive("$IMPORT_PREFIX/share/x") } }.isFailure).isTrue()
        }
    }

    private class Hub(val server: DBusConnection, val service: ImportServiceFixture) {
        val transfer get() = service.transfer
        val arguments get() = service.arguments
        val registered get() = service.registered
    }

    private fun withHub(block: (Hub, String, Path) -> Unit) {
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
            connection(address).use { server ->
                val fixture = ImportServiceFixture()
                server.exportObject("/", fixture)
                server.exportObject(fixture.transfer.path, fixture.transfer)
                server.requestBusName(CONTENT_HUB_SERVICE)
                val root = directory.newFolder("HubIncoming").toPath().toRealPath()
                val hub = Hub(server, fixture)
                block(hub, address, root)
            }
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

internal class ImportServiceFixture : ContentHubImportServiceWire {
    val transfer = ImportTransferFixture("$IMPORT_PREFIX/import/7")
    var arguments = emptyList<String>()
    val registered = mutableListOf<Pair<String, String>>()
    override fun getObjectPath(): String = "/"
    override fun knownSourcesForType(type: String): List<Variant<*>> =
        listOf(Variant(WirePeer("gallery.fixture", "Fixture gallery", byteArrayOf(), "", false)))
    override fun createImportFromPeer(peer: String, app: String, type: String): DBusPath {
        arguments = listOf(peer, app, type)
        return DBusPath(transfer.path)
    }
    override fun registerImportExportHandler(id: String, handler: String) {
        registered += id to handler
    }
}

internal class ImportTransferFixture(val path: String) : ContentHubImportTransferWire {
    val log = CopyOnWriteArrayList<String>()
    var states = mutableListOf(3)
    var items = emptyList<Path>()
    var rawUris: List<String>? = null
    override fun getObjectPath(): String = path
    override fun start() {
        log += "start"
    }
    override fun state(): Int = if (states.size > 1) states.removeAt(0) else states.first()
    override fun collect(): List<Variant<*>> {
        log += "collect"
        val uris = rawUris ?: items.map { it.toUri().toASCIIString() }
        return uris.map { Variant(ContentHubFileItem("", byteArrayOf(), "", it), "(sayss)") }
    }
    override fun finish() {
        log += "finalize"
    }
    override fun abort() {
        log += "abort"
    }
}

private const val IMPORT_APP = "mail-demo.thomasredstone_mail-demo_0.1.30"
private const val IMPORT_PREFIX = "/transfers/mail_2ddemo_2ethomasredstone_5fmail_2ddemo_5f0_2e1_2e30"
