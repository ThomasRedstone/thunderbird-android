package net.thunderbird.app.ubuntutouch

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
 * The sender's picture, or its initial when the contact has no picture. Null (no avatar slot) when contact pictures
 * are off or the phone has no address book, so nothing changes where there is no contact source.
 */
internal fun UtMessageListSettings.senderAvatar(name: String, senderAddress: String): Avatar? {
    if (!showContactPictures || contacts == null) return null
    val photoUrl = contactOf(senderAddress)?.photoUrl
    return if (photoUrl != null) {
        Avatar.Image(photoUrl)
    } else {
        Avatar.Monogram(contactLetter(name.takeIf { it != senderAddress }, senderAddress.ifBlank { name }))
    }
}

/** The contact picture URL for the reader header; null when pictures are off or the sender has none. */
internal fun UtMessageListSettings.senderPhotoUrl(senderAddress: String?): String? =
    if (showContactPictures && senderAddress != null) contactOf(senderAddress)?.photoUrl else null
