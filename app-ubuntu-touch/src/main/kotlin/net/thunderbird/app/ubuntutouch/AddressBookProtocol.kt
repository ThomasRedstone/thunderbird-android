package net.thunderbird.app.ubuntutouch

import java.util.Base64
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

/** The only vCard properties the recipient picker and contact display need; the service strips everything else. */
internal val ADDRESS_BOOK_FIELDS = listOf("N", "FN", "EMAIL", "NICKNAME", "X-QTPROJECT-FAVORITE", "PHOTO")

/** One address book card, reduced to what the app shows. Never logged: it holds names, addresses and pictures. */
internal data class AddressBookCard(
    val name: String?,
    val emails: List<String>,
    val starred: Boolean,
    val photo: CardPhoto?,
) {
    override fun toString(): String = "AddressBookCard(redacted)"
}

/** A card's picture: a local file the service points at, or image bytes carried inline in the vCard. */
internal sealed interface CardPhoto {
    data class File(val url: String) : CardPhoto {
        override fun toString(): String = "CardPhoto.File(redacted)"
    }

    class Inline(val bytes: ByteArray) : CardPhoto {
        override fun equals(other: Any?): Boolean = other is Inline && bytes.contentEquals(other.bytes)

        override fun hashCode(): Int = bytes.contentHashCode()

        override fun toString(): String = "CardPhoto.Inline(redacted)"
    }
}

/** Larger inline pictures are dropped: a contact picture is drawn at avatar size. */
internal const val MAX_INLINE_PHOTO_BYTES = 1 shl 20

/** One suggestion per EMAIL property. Malformed cards yield nothing; they never throw. */
internal fun contactsFromVCard(vcard: String): List<ContactSuggestion> {
    val card = parseVCard(vcard)
    return card.emails.map { ContactSuggestion(card.name, it, card.starred, 0, card.name?.lowercase()) }
}

/** Reads the properties of [ADDRESS_BOOK_FIELDS]. Malformed cards yield an empty card; they never throw. */
internal fun parseVCard(vcard: String): AddressBookCard {
    val lines = unfoldVCard(vcard)
    var formatted: String? = null
    var structured: String? = null
    var nickname: String? = null
    var starred = false
    var photo: CardPhoto? = null
    val emails = mutableListOf<String>()
    for (line in lines) {
        val colon = line.indexOf(':')
        if (colon <= 0) continue
        val header = line.substring(0, colon)
        val property = header.substringBefore(';').substringAfterLast('.').uppercase()
        val value = line.substring(colon + 1)
        when (property) {
            "FN" -> formatted = unescapeVCard(value).trim().ifEmpty { null }

            "N" -> structured = structuredName(value)

            "NICKNAME" -> nickname = unescapeVCard(value).trim().ifEmpty { null }

            "EMAIL" -> unescapeVCard(value).trim().takeIf { it.isNotEmpty() }?.let(emails::add)

            "X-QTPROJECT-FAVORITE" -> starred = value.substringBefore(';').trim().let {
                it.equals("true", ignoreCase = true) || it == "1"
            }

            "PHOTO" -> photo = photo ?: cardPhoto(header.substringAfter(';', "").uppercase(), value.trim())
        }
    }
    return AddressBookCard(formatted ?: structured ?: nickname, emails, starred, photo)
}

/**
 * A PHOTO property as vCard 3.0 and 4.0 write it: `VALUE=URI` with a `file:` URL or absolute path, a `data:` URI, or
 * base64 under `ENCODING=b`. Remote (`http`) pictures are ignored, since showing one would make the app fetch it.
 */
private fun cardPhoto(parameters: String, value: String): CardPhoto? = when {
    value.isEmpty() -> null

    value.startsWith("file:", ignoreCase = true) -> CardPhoto.File(value)

    value.startsWith("/") -> CardPhoto.File("file://$value")

    value.startsWith("data:", ignoreCase = true) ->
        value.substringAfter(',', "").takeIf { value.substringBefore(',').endsWith("base64", ignoreCase = true) }
            ?.let(::inlinePhoto)

    "ENCODING=B" in parameters || "BASE64" in parameters -> inlinePhoto(value)

    else -> null
}

private fun inlinePhoto(base64: String): CardPhoto? {
    val tooLong = base64.length > MAX_INLINE_PHOTO_BYTES * BASE64_EXPANSION / BASE64_PAYLOAD
    val bytes = if (tooLong) null else runCatching { Base64.getMimeDecoder().decode(base64) }.getOrNull()
    return bytes?.takeIf { it.isNotEmpty() && it.size <= MAX_INLINE_PHOTO_BYTES }?.let(CardPhoto::Inline)
}

private const val BASE64_EXPANSION = 4
private const val BASE64_PAYLOAD = 3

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
