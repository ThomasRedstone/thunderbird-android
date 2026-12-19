package net.thunderbird.app.ubuntutouch

import com.sun.security.auth.module.UnixSystem
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.thunderbird.core.common.contact.ContactIdentity
import net.thunderbird.core.common.contact.ContactLookup
import net.thunderbird.core.common.contact.ContactSuggestion
import net.thunderbird.core.common.contact.ContactSuggestionSource
import net.thunderbird.core.common.contact.rankContactSuggestions
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder

/**
 * Read-only view of the phone's address book (address-book-service over the session bus): recipient suggestions, and
 * the names and pictures behind email addresses ([lookup]).
 *
 * The whole book is read once and cached for [ttl]; typing then filters in memory, so each keystroke costs no D-Bus
 * traffic. A fresh short-lived connection is used per refresh. When the service is missing or fails the source
 * returns no suggestions and retries on the next query.
 *
 * Pictures the service points at by `file:` URL are offered only if this process can read the file. Pictures carried
 * inline in the vCard are written under [photoDirectory] (nothing is kept when it is null) so an image loader can
 * open them; files there that are no longer used are removed on each refresh.
 */
internal class DbusContactSource(
    private val connect: () -> DBusConnection = ::addressBookConnection,
    private val ttl: Duration = 5.minutes,
    private val clock: TimeSource.WithComparableMarks = TimeSource.Monotonic,
    private val photoDirectory: Path? = null,
) : ContactSuggestionSource {
    private val lock = Mutex()
    private var cached: AddressBook? = null
    private var loadedAt = clock.markNow()
    private val mutableLookup = MutableStateFlow<ContactLookup?>(null)

    /** The newest address book contents as a lookup; null until the first successful read. A new value per change. */
    val lookup: StateFlow<ContactLookup?> = mutableLookup

    override suspend fun suggest(query: String, limit: Int): List<ContactSuggestion> {
        if (query.isBlank()) return emptyList()
        return rankContactSuggestions(book().suggestions, query, limit)
    }

    /** Reads the address book now if the cache is older than the ttl, so [lookup] is populated and current. */
    suspend fun refresh() {
        book()
    }

    /** Drops the cache so the next query rereads the address book. */
    suspend fun invalidate() = lock.withLock { cached = null }

    private suspend fun book(): AddressBook = lock.withLock {
        val current = cached
        if (current != null && loadedAt.elapsedNow() < ttl) {
            current
        } else {
            val loaded = withContext(Dispatchers.IO) { runCatchingNonCancellation { readAll() } }
            if (loaded != null) {
                cached = loaded
                loadedAt = clock.markNow()
                if (mutableLookup.value != loaded) mutableLookup.value = loaded
            }
            loaded ?: current ?: AddressBook()
        }
    }

    private fun readAll(): AddressBook = connect().use { connection ->
        val book = connection.getRemoteObject(ADDRESS_BOOK_SERVICE, ADDRESS_BOOK_PATH, AddressBookWire::class.java)
        val path = book.query("", "", -1, false, emptyList()).path
        val view = connection.getRemoteObject(ADDRESS_BOOK_SERVICE, path, AddressBookViewWire::class.java)
        try {
            val count = view.count()
            val cards = buildList {
                var start = 0
                while (start < count && start < MAX_CONTACTS) {
                    val page = view.contactsDetails(ADDRESS_BOOK_FIELDS, start, PAGE_SIZE)
                    if (page.isEmpty()) break
                    page.forEach { add(parseVCard(it)) }
                    start += PAGE_SIZE
                }
            }
            addressBookOf(cards)
        } finally {
            runCatching { view.close() }
        }
    }

    private fun addressBookOf(cards: List<AddressBookCard>): AddressBook {
        val suggestions = cards.flatMap { card ->
            card.emails.map { ContactSuggestion(card.name, it, card.starred, 0, card.name?.lowercase()) }
        }
        val kept = mutableSetOf<Path>()
        val identities = linkedMapOf<String, ContactIdentity>()
        for (card in cards) {
            if (card.name == null && card.photo == null) continue
            val photoUrl = card.photo?.let { photoUrlFor(it, kept) }
            for (email in card.emails) {
                val key = email.trim().lowercase()
                val known = identities[key]
                // The first card with an address wins, but a later card for the same address may supply its picture.
                if (known == null) {
                    identities[key] = ContactIdentity(card.name, photoUrl)
                } else if (known.photoUrl == null && photoUrl != null) {
                    identities[key] = known.copy(photoUrl = photoUrl)
                }
            }
        }
        photoDirectory?.let { removeUnused(it, kept) }
        return AddressBook(suggestions, identities)
    }

    private fun photoUrlFor(photo: CardPhoto, kept: MutableSet<Path>): String? = runCatchingNonCancellation {
        when (photo) {
            is CardPhoto.File -> photo.url.takeIf { isReadableFile(it) }

            is CardPhoto.Inline -> photoDirectory?.let { directory ->
                val file = directory.resolve(sha256(photo.bytes) + ".img")
                if (!Files.exists(file)) writePrivately(directory, file, photo.bytes)
                kept.add(file)
                file.toUri().toString()
            }
        }
    }

    private fun isReadableFile(url: String): Boolean = Files.isRegularFile(Path.of(URI(url))) &&
        Files.isReadable(Path.of(URI(url)))

    private fun writePrivately(directory: Path, target: Path, bytes: ByteArray) {
        Files.createDirectories(directory)
        val temporary = Files.createTempFile(directory, "photo", ".tmp")
        try {
            Files.write(temporary, bytes)
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private fun removeUnused(directory: Path, kept: Set<Path>) {
        if (!Files.isDirectory(directory)) return
        runCatchingNonCancellation {
            Files.newDirectoryStream(directory, "*.img").use { stream ->
                stream.filter { it !in kept }.forEach { Files.deleteIfExists(it) }
            }
        }
    }

    private companion object {
        const val PAGE_SIZE = 200
        const val MAX_CONTACTS = 20_000
    }
}

/** One read of the address book: the recipient candidates and the identity behind each (lowercased) address. */
private data class AddressBook(
    val suggestions: List<ContactSuggestion> = emptyList(),
    val identities: Map<String, ContactIdentity> = emptyMap(),
) : ContactLookup {
    override fun contactFor(emailAddress: String): ContactIdentity? = identities[emailAddress.trim().lowercase()]

    override fun toString(): String = "AddressBook(redacted)"
}

private fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

private inline fun <T> runCatchingNonCancellation(work: () -> T): T? = try {
    work()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

private fun addressBookConnection(): DBusConnection {
    val builder = DBusConnectionBuilder.forSessionBus().withShared(false)
    builder.transportConfig().configureSasl().withSaslUid(UnixSystem().uid)
    return builder.build()
}
