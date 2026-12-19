package net.thunderbird.core.common.contact

/**
 * What the platform address book knows about one person, independent of the platform that supplied it.
 *
 * [photoUrl] is something an image loader can open (a `file:` URL on Ubuntu Touch, a `content:` URI string on
 * Android); null when the contact has no picture.
 */
data class ContactIdentity(
    val name: String?,
    val photoUrl: String? = null,
) {
    override fun toString(): String = "ContactIdentity(redacted)"
}

/**
 * Read-only lookup of the contact behind an email address, used to show contact names and pictures in the message
 * list and reader. Thunderbird Android's `ContactRepository` is one implementation, the Ubuntu Touch address book
 * another.
 */
fun interface ContactLookup {
    /** The contact owning [emailAddress] (compared case-insensitively), or null when there is none. */
    fun contactFor(emailAddress: String): ContactIdentity?
}
