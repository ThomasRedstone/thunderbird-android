package net.thunderbird.app.ubuntutouch

import androidx.compose.ui.graphics.Color
import net.thunderbird.app.ubuntutouch.settings.UtMessageListSettings
import net.thunderbird.core.common.contact.ContactIdentity
import net.thunderbird.feature.mail.message.list.ui.state.Avatar
import net.thunderbird.feature.mail.message.reader.api.domain.contactLetter

/**
 * Thunderbird's "show contact names" and "show contact pictures" for the sender of a message, read from the phone
 * address book in [UtMessageListSettings.contacts]. A message from several senders is left as it is: the list keeps
 * one name string for them all, so there is no single contact to read.
 */
private fun UtMessageListSettings.contactOf(senderAddress: String): ContactIdentity? {
    val address = senderAddress.trim()
    if (contacts == null || address.isEmpty() || ',' in address) return null
    return contacts.contactFor(address)
}

/** The contact's name when [UtMessageListSettings.showContactNames] is on and the sender is a contact; else [name]. */
internal fun UtMessageListSettings.senderDisplayName(name: String, senderAddress: String): String {
    if (!showContactNames) return name
    return contactOf(senderAddress)?.name?.takeIf { it.isNotBlank() } ?: name
}

/**
 * The sender's picture, or its initial when the contact has no picture or the phone has no address book, as
 * Thunderbird draws a letter tile for every sender it has no picture of. Null (no avatar slot) when contact pictures
 * are off.
 */
internal fun UtMessageListSettings.senderAvatar(name: String, senderAddress: String): Avatar? {
    if (!showContactPictures) return null
    val photoUrl = contactOf(senderAddress)?.photoUrl
    return if (photoUrl != null) {
        Avatar.Image(photoUrl)
    } else {
        Avatar.Monogram(contactLetter(name.takeIf { it != senderAddress }, senderAddress.ifBlank { name }))
    }
}

/**
 * Thunderbird's letter-tile colour for a sender without a picture (ContactLetterBitmapCreator.calcUnknownContactColor
 * over its dark theme's contact_picture_fallback_background_colors): the hash of the sender's address and name picks
 * one of fifteen Material 600 colours, so a sender keeps one colour throughout the list.
 */
internal fun unknownContactColor(address: String, personal: String?): Color {
    val hash = 31 * address.hashCode() + (personal?.hashCode() ?: 0)
    return Color(UNKNOWN_CONTACT_COLORS[(hash and Int.MAX_VALUE) % UNKNOWN_CONTACT_COLORS.size])
}

@Suppress("MagicNumber") // Thunderbird's fallback colours, as ARGB.
private val UNKNOWN_CONTACT_COLORS = longArrayOf(
    0xFFE53935, // red 600
    0xFF5E35B1, // deep purple 600
    0xFF039BE5, // light blue 600
    0xFF43A047, // green 600
    0xFFF4511E, // deep orange 600
    0xFF546E7A, // blue grey 600
    0xFFD81B60, // pink 600
    0xFF3949AB, // indigo 600
    0xFF00ACC1, // cyan 600
    0xFFFFB300, // amber 600
    0xFF6D4C41, // brown 600
    0xFF8E24AA, // purple 600
    0xFF1E88E5, // blue 600
    0xFF00897B, // teal 600
    0xFFFB8C00, // orange 600
)

/** The contact picture URL for the reader header; null when pictures are off or the sender has none. */
internal fun UtMessageListSettings.senderPhotoUrl(senderAddress: String?): String? =
    if (showContactPictures && senderAddress != null) contactOf(senderAddress)?.photoUrl else null
