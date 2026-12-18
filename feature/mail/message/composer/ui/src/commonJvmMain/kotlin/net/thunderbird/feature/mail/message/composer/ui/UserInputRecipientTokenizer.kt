package net.thunderbird.feature.mail.message.composer.ui

import com.fsck.k9.mail.Address
import net.thunderbird.feature.mail.message.composer.response.NonAsciiEmailAddressException
import net.thunderbird.feature.mail.message.composer.response.UserInputEmailAddressParser

/**
 * Chips for the text of a recipient field. Each entry the lenient address splitter finds is checked with the shared
 * [UserInputEmailAddressParser]: an entry it rejects (no domain, non-ASCII, bad host) becomes an invalid chip, and
 * repeated addresses (case-insensitive) collapse into one chip.
 */
public class UserInputRecipientTokenizer(private val parser: UserInputEmailAddressParser) : RecipientTokenizer {
    override fun tokenize(text: String): List<RecipientChip> {
        val seen = HashSet<String>()
        return Address.parseUnencoded(text).mapNotNull { entry ->
            val display = entry.toString()
            val valid = try {
                parser.parse(display).size == 1
            } catch (_: NonAsciiEmailAddressException) {
                false
            }
            val address = entry.address.orEmpty()
            if (seen.add(address.lowercase())) RecipientChip(display, address, valid) else null
        }
    }
}
