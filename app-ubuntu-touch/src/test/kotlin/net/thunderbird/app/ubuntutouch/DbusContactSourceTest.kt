package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import com.sun.security.auth.module.UnixSystem
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DbusContactSourceTest {
    @get:Rule val directory = TemporaryFolder()

    private val cards = listOf(
        "BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Alice Archer\r\nN:Archer;Alice;;;\r\n" +
            "EMAIL;TYPE=INTERNET:alice@example.org\r\nEMAIL:alice.work@example.org\r\nEND:VCARD\r\n",
        "BEGIN:VCARD\r\nN:Brown;Bob;;;\r\nEMAIL:bob@example.org\r\nX-QTPROJECT-FAVORITE:true\r\nEND:VCARD\r\n",
        "BEGIN:VCARD\r\nFN:No Mail\r\nEND:VCARD\r\n",
    )

    @Test
    fun `reads the address book over the session bus once and filters locally`() {
        withBus { address ->
            val book = FakeBook(cards)
            connection(address).use { server ->
                server.exportObject(ADDRESS_BOOK_PATH, book)
                server.exportObject(VIEW_PATH, book.view)
                server.requestBusName(ADDRESS_BOOK_SERVICE)
                val source = DbusContactSource({ connection(address) })
                runBlocking {
                    val found = source.suggest("ali", 10)
                    assertThat(found.map { it.emailAddress })
                        .containsExactly("alice@example.org", "alice.work@example.org")
                    assertThat(found.first().name).isEqualTo("Alice Archer")
                    assertThat(source.suggest("bob", 10).single().starred).isEqualTo(true)
                    assertThat(source.suggest("nobody", 10)).isEmpty()
                }
                assertThat(book.queries).isEqualTo(1)
                assertThat(book.view.closed).isEqualTo(1)
                assertThat(book.view.requestedFields).isEqualTo(ADDRESS_BOOK_FIELDS)
            }
        }
    }

    @Test
    fun `missing service gives no suggestions`() {
        withBus { address ->
            val source = DbusContactSource({ connection(address) })
            assertThat(runBlocking { source.suggest("ali", 10) }).isEmpty()
        }
    }

    @Test
    fun `vcard parsing handles folding escapes and structured names`() {
        val parsed = contactsFromVCard("BEGIN:VCARD\nN:O\\;Neil;Pat;;;\nEMAIL:p\n @x.org\nNICKNAME:pn\nEND:VCARD")
        assertThat(parsed.map { it.emailAddress }).containsExactly("p@x.org")
        assertThat(parsed.single().name).isEqualTo("Pat O;Neil")
        assertThat(contactsFromVCard("garbage")).isEmpty()
    }

    @Test
    fun `lookup gives the name and a readable file picture of a contact`() {
        val picture = directory.newFile("a.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val card = "BEGIN:VCARD\r\nFN:Alice Archer\r\nEMAIL:Alice@Example.org\r\n" +
            "PHOTO;VALUE=URI:${picture.toURI()}\r\nEND:VCARD\r\n"
        val lookup = loadLookup(listOf(card))
        val found = checkNotNull(lookup.contactFor("alice@example.org"))
        assertThat(found.name).isEqualTo("Alice Archer")
        assertThat(found.photoUrl).isEqualTo(picture.toURI().toString())
        assertThat(lookup.contactFor("nobody@example.org")).isNull()
    }

    @Test
    fun `inline pictures are cached as files and unreadable or remote ones are left out`() {
        val cache = directory.newFolder("photos").toPath()
        val inline = java.util.Base64.getEncoder().encodeToString(byteArrayOf(9, 8, 7))
        val cards = listOf(
            card("Inline", "inline@example.org", "PHOTO;ENCODING=b;TYPE=JPEG:$inline"),
            card("Missing", "missing@example.org", "PHOTO;VALUE=URI:file:///nonexistent/p.jpg"),
            card("Remote", "remote@example.org", "PHOTO;VALUE=URI:https://example.org/p.jpg"),
        )
        val lookup = loadLookup(cards, cache)
        val url = checkNotNull(lookup.contactFor("inline@example.org")?.photoUrl)
        assertThat(java.nio.file.Files.readAllBytes(java.nio.file.Path.of(java.net.URI(url))).toList())
            .containsExactly(9.toByte(), 8.toByte(), 7.toByte())
        assertThat(lookup.contactFor("missing@example.org")?.photoUrl).isNull()
        assertThat(lookup.contactFor("missing@example.org")?.name).isEqualTo("Missing")
        assertThat(lookup.contactFor("remote@example.org")?.photoUrl).isNull()
    }

    private fun card(name: String, email: String, photo: String) =
        "BEGIN:VCARD\r\nFN:$name\r\nEMAIL:$email\r\n$photo\r\nEND:VCARD\r\n"

    private fun loadLookup(
        cards: List<String>,
        photos: java.nio.file.Path? = null,
    ): net.thunderbird.core.common.contact.ContactLookup {
        var result: net.thunderbird.core.common.contact.ContactLookup? = null
        withBus { address ->
            val book = FakeBook(cards)
            connection(address).use { server ->
                server.exportObject(ADDRESS_BOOK_PATH, book)
                server.exportObject(VIEW_PATH, book.view)
                server.requestBusName(ADDRESS_BOOK_SERVICE)
                val source = DbusContactSource({ connection(address) }, photoDirectory = photos)
                runBlocking { source.refresh() }
                result = source.lookup.value
            }
        }
        return checkNotNull(result)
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

    private class FakeBook(cards: List<String>) : AddressBookWire {
        var queries = 0
        val view = FakeView(cards)
        override fun getObjectPath() = ADDRESS_BOOK_PATH
        override fun query(
            clause: String,
            sort: String,
            maxCount: Int,
            showInvisible: Boolean,
            sources: List<String>,
        ): DBusPath {
            queries++
            return DBusPath(VIEW_PATH)
        }
    }

    private class FakeView(private val cards: List<String>) : AddressBookViewWire {
        var closed = 0
        var requestedFields = emptyList<String>()
        override fun getObjectPath() = VIEW_PATH
        override fun count() = cards.size
        override fun close() {
            closed++
        }
        override fun contactsDetails(fields: List<String>, startIndex: Int, pageSize: Int): List<String> {
            requestedFields = fields
            return cards.drop(startIndex).take(pageSize)
        }
    }

    private companion object {
        const val VIEW_PATH = "/com/canonical/pim/AddressBookView/1"
    }
}
