package com.fsck.k9.contacts

import com.fsck.k9.mail.Address
import net.thunderbird.feature.mail.message.reader.api.domain.contactLetter

class ContactLetterExtractor {
    fun extractContactLetter(address: Address): String {
        return contactLetter(address.personal, address.address)
    }
}
