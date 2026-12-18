package net.thunderbird.app.ubuntutouch

import com.sun.security.auth.module.UnixSystem
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.thunderbird.core.common.contact.ContactSuggestion
import net.thunderbird.core.common.contact.ContactSuggestionSource
import net.thunderbird.core.common.contact.rankContactSuggestions
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder

/**
 * Read-only recipient suggestions from the phone's address book (address-book-service over the session bus).
 *
 * The whole book is read once and cached for [ttl]; typing then filters in memory, so each keystroke costs no D-Bus
 * traffic. A fresh short-lived connection is used per refresh. When the service is missing or fails the source
 * returns no suggestions and retries on the next query.
 */
internal class DbusContactSource(
    private val connect: () -> DBusConnection = ::addressBookConnection,
    private val ttl: Duration = 5.minutes,
    private val clock: TimeSource.WithComparableMarks = TimeSource.Monotonic,
) : ContactSuggestionSource {
    private val lock = Mutex()
    private var cached: List<ContactSuggestion>? = null
    private var loadedAt = clock.markNow()

    override suspend fun suggest(query: String, limit: Int): List<ContactSuggestion> {
        if (query.isBlank()) return emptyList()
        val all = lock.withLock {
            val current = cached
            if (current != null && loadedAt.elapsedNow() < ttl) {
                current
            } else {
                val loaded = withContext(Dispatchers.IO) { runCatchingNonCancellation { readAll() } }
                if (loaded != null) {
                    cached = loaded
                    loadedAt = clock.markNow()
                }
                loaded ?: current.orEmpty()
            }
        }
        return rankContactSuggestions(all, query, limit)
    }

    /** Drops the cache so the next query rereads the address book. */
    suspend fun invalidate() = lock.withLock { cached = null }

    private fun readAll(): List<ContactSuggestion> = connect().use { connection ->
        val book = connection.getRemoteObject(ADDRESS_BOOK_SERVICE, ADDRESS_BOOK_PATH, AddressBookWire::class.java)
        val path = book.query("", "", -1, false, emptyList()).path
        val view = connection.getRemoteObject(ADDRESS_BOOK_SERVICE, path, AddressBookViewWire::class.java)
        try {
            val count = view.count()
            buildList {
                var start = 0
                while (start < count && start < MAX_CONTACTS) {
                    val page = view.contactsDetails(ADDRESS_BOOK_FIELDS, start, PAGE_SIZE)
                    if (page.isEmpty()) break
                    page.forEach { addAll(contactsFromVCard(it)) }
                    start += PAGE_SIZE
                }
            }
        } finally {
            runCatching { view.close() }
        }
    }

    private companion object {
        const val PAGE_SIZE = 200
        const val MAX_CONTACTS = 20_000
    }
}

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
