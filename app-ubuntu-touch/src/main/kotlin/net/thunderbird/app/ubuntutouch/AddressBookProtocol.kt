package net.thunderbird.app.ubuntutouch

import net.thunderbird.core.common.contact.ContactSuggestion
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.DBusMemberName
import org.freedesktop.dbus.interfaces.DBusInterface

internal const val ADDRESS_BOOK_SERVICE = "com.canonical.pim"
internal const val ADDRESS_BOOK_PATH = "/com/canonical/pim/AddressBook"

/** address-book-service (galera) session-bus API; see lib/addressbook-adaptor.h upstream. */
@JvmSuppressWildcards
@DBusInterfaceName("com.canonical.pim.AddressBook")
internal interface AddressBookWire : DBusInterface {
    /** Empty [clause] and [sources] select everything; the reply is the path of a view object. */
    @DBusMemberName("query")
    fun query(clause: String, sort: String, maxCount: Int, showInvisible: Boolean, sources: List<String>): DBusPath
}

@JvmSuppressWildcards
@DBusInterfaceName("com.canonical.pim.AddressBookView")
internal interface AddressBookViewWire : DBusInterface {
    @DBusMemberName("contactsDetails")
    fun contactsDetails(fields: List<String>, startIndex: Int, pageSize: Int): List<String>

    @DBusMemberName("count")
    fun count(): Int

    @DBusMemberName("close")
    fun close()
}

/** The only vCard properties the recipient picker needs; the service strips everything else. */
internal val ADDRESS_BOOK_FIELDS = listOf("N", "FN", "EMAIL", "NICKNAME", "X-QTPROJECT-FAVORITE")

/** One suggestion per EMAIL property. Malformed cards yield nothing; they never throw. */
internal fun contactsFromVCard(vcard: String): List<ContactSuggestion> {
    val lines = unfoldVCard(vcard)
    var formatted: String? = null
    var structured: String? = null
    var nickname: String? = null
    var starred = false
    val emails = mutableListOf<String>()
    for (line in lines) {
        val colon = line.indexOf(':')
        if (colon <= 0) continue
        val property = line.substring(0, colon).substringBefore(';').substringAfterLast('.').uppercase()
        val value = line.substring(colon + 1)
        when (property) {
            "FN" -> formatted = unescapeVCard(value).trim().ifEmpty { null }

            "N" -> structured = structuredName(value)

            "NICKNAME" -> nickname = unescapeVCard(value).trim().ifEmpty { null }

            "EMAIL" -> unescapeVCard(value).trim().takeIf { it.isNotEmpty() }?.let(emails::add)

            "X-QTPROJECT-FAVORITE" -> starred = value.substringBefore(';').trim().let {
                it.equals("true", ignoreCase = true) || it == "1"
            }
        }
    }
    val name = formatted ?: structured ?: nickname
    return emails.map { ContactSuggestion(name, it, starred, 0, name?.lowercase()) }
}

private fun unfoldVCard(vcard: String): List<String> {
    val result = mutableListOf<StringBuilder>()
    for (raw in vcard.split("\r\n", "\n")) {
        if ((raw.startsWith(" ") || raw.startsWith("\t")) && result.isNotEmpty()) {
            result.last().append(raw, 1, raw.length)
        } else {
            result.add(StringBuilder(raw))
        }
    }
    return result.map { it.toString() }
}

private fun structuredName(value: String): String? {
    val parts = splitUnescaped(value)
    val family = parts.getOrNull(0).orEmpty()
    val given = parts.getOrNull(1).orEmpty()
    return listOf(given, family).map { unescapeVCard(it).trim() }.filter { it.isNotEmpty() }
        .joinToString(" ").ifEmpty { null }
}

private fun splitUnescaped(value: String): List<String> {
    val parts = mutableListOf<String>()
    val current = StringBuilder()
    var escaped = false
    for (c in value) {
        when {
            escaped -> {
                current.append('\\').append(c)
                escaped = false
            }

            c == '\\' -> escaped = true

            c == ';' -> {
                parts.add(current.toString())
                current.clear()
            }

            else -> current.append(c)
        }
    }
    parts.add(current.toString())
    return parts
}

private fun unescapeVCard(value: String): String {
    val out = StringBuilder()
    var i = 0
    while (i < value.length) {
        val c = value[i]
        if (c == '\\' && i + 1 < value.length) {
            val next = value[i + 1]
            out.append(if (next == 'n' || next == 'N') '\n' else next)
            i += 2
        } else {
            out.append(c)
            i++
        }
    }
    return out.toString()
}
