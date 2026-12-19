package com.fsck.k9.message

import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.android.account.QuoteStyle

/**
 * The fields of a draft's `X-K9mail-Identity` header a JVM client uses, read as `MessageCompose.processDraftMessage`
 * reads them (through [IdentityHeaderParser]) and written by [IdentityHeaderWriter]. A field the header does not hold,
 * or holds in a form Thunderbird would not accept, is null or the default.
 */
public data class DraftIdentityHeader(
    val bodyLength: Int = 0,
    val name: String = "",
    val email: String = "",
    val quotedTextMode: QuotedTextMode = QuotedTextMode.SHOW,
    val cursorPosition: Int = 0,
    val quoteStyle: QuoteStyle? = null,
    val messageFormat: DraftMessageFormat = DraftMessageFormat.TEXT,
    /** A signature saved with the draft because it differs from the identity's; null when the identity's applies. */
    val signature: String? = null,
    val signatureIsHtml: Boolean = false,
) {
    public companion object {
        public fun parse(header: String?, logger: Logger): DraftIdentityHeader {
            val fields = IdentityHeaderParser.parse(header, logger)
            return DraftIdentityHeader(
                bodyLength = fields[IdentityField.LENGTH]?.toIntOrNull() ?: 0,
                name = fields[IdentityField.NAME].orEmpty(),
                email = fields[IdentityField.EMAIL].orEmpty(),
                quotedTextMode = fields[IdentityField.QUOTED_TEXT_MODE]?.let { enumOrNull<QuotedTextMode>(it) }
                    ?: QuotedTextMode.SHOW,
                cursorPosition = fields[IdentityField.CURSOR_POSITION]?.toIntOrNull() ?: 0,
                quoteStyle = fields[IdentityField.QUOTE_STYLE]?.let { enumOrNull<QuoteStyle>(it) },
                messageFormat = fields[IdentityField.MESSAGE_FORMAT]?.let { enumOrNull<DraftMessageFormat>(it) }
                    ?: DraftMessageFormat.TEXT,
                signature = fields[IdentityField.SIGNATURE],
                signatureIsHtml = fields[IdentityField.SIGNATURE_IS_HTML].toBoolean(),
            )
        }

        private inline fun <reified E : Enum<E>> enumOrNull(name: String): E? = enumValues<E>().firstOrNull {
            it.name == name
        }
    }
}
