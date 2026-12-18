package com.fsck.k9.message

import com.fsck.k9.mail.filter.Base64
import java.net.URLDecoder
import net.thunderbird.components.core.logging.Logger

private const val TAG = "IdentityHeaderParser"

public object IdentityHeaderParser {
    /**
     * Parse an identity string. Handles both legacy and new (!) style identities.
     *
     * @return A map containing the value for each [IdentityField] in the identity string.
     */
    @JvmStatic
    public fun parse(identityString: String?, logger: Logger): Map<IdentityField, String> {
        val identity = HashMap<IdentityField, String>()

        logger.debug(TAG, null) { "Decoding identity: $identityString" }

        if (identityString.isNullOrEmpty()) return identity

        val encodedString = identityString.replace(Regex("\r?\n "), "")

        // Check to see if this is a "next gen" identity.
        if (encodedString[0] == IdentityField.IDENTITY_VERSION_1[0] && encodedString.length > 2) {
            val query = parseQuery(encodedString.substring(1)) // Cut off the ! at the beginning.
            for (key in IdentityField.entries) {
                query[key.value()]?.let { identity[key] = it }
            }

            logger.debug(TAG, null) { "Decoded identity: $identity" }

            // Sanity check our Integers so that recipients of this result don't have to.
            for (key in IdentityField.getIntegerFields()) {
                val value = identity[key]
                if (value != null && value.toIntOrNull() == null) {
                    logger.error(TAG, null) { "Invalid ${key.name} field in identity: $value" }
                }
            }
        } else {
            parseLegacy(encodedString, identity, logger)
        }

        return identity
    }

    private fun parseLegacy(encodedString: String, identity: MutableMap<IdentityField, String>, logger: Logger) {
        logger.debug(TAG, null) { "Got a saved legacy identity: $encodedString" }

        val tokens = encodedString.split(':').filter { it.isNotEmpty() }.iterator()

        // First item is the body length. We use this to separate the composed reply from the quoted text.
        if (tokens.hasNext()) {
            val bodyLength = Base64.decode(tokens.next())
            val parsed = bodyLength.toIntOrNull()
            if (parsed != null) {
                identity[IdentityField.LENGTH] = parsed.toString()
            } else {
                logger.error(TAG, null) { "Unable to parse bodyLength '$bodyLength'" }
            }
        }
        val rest = listOf(
            IdentityField.SIGNATURE,
            IdentityField.NAME,
            IdentityField.EMAIL,
            IdentityField.QUOTED_TEXT_MODE,
        )
        for (field in rest) {
            if (!tokens.hasNext()) break
            identity[field] = Base64.decode(tokens.next())
        }
    }

    /** Equivalent of `Uri.getQueryParameter`: first value wins, `+` and `%xx` are decoded. */
    private fun parseQuery(query: String): Map<String, String> {
        val result = HashMap<String, String>()
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val separator = pair.indexOf('=')
            val name = decode(if (separator < 0) pair else pair.substring(0, separator))
            val value = if (separator < 0) "" else decode(pair.substring(separator + 1))
            result.putIfAbsent(name, value)
        }
        return result
    }

    private fun decode(value: String): String = try {
        URLDecoder.decode(value, "UTF-8")
    } catch (_: IllegalArgumentException) {
        value
    }
}
