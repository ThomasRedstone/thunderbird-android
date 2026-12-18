package com.fsck.k9.message

/**
 * Fields of the identity header stored in drafts.
 *
 * The values are one or two letters simply to save space.
 */
public enum class IdentityField(private val value: String) {
    LENGTH("l"),
    OFFSET("o"),
    FOOTER_OFFSET("fo"),
    PLAIN_LENGTH("pl"),
    PLAIN_OFFSET("po"),
    MESSAGE_FORMAT("f"),
    MESSAGE_READ_RECEIPT("r"),
    SIGNATURE("s"),
    SIGNATURE_IS_HTML("sh"),
    NAME("n"),
    EMAIL("e"),

    // TODO - store a reference to the message being replied so we can mark it at the time of send.
    ORIGINAL_MESSAGE("m"),

    /** Where in the message your cursor was when you saved. */
    CURSOR_POSITION("p"),
    QUOTED_TEXT_MODE("q"),
    QUOTE_STYLE("qs"),
    ;

    public fun value(): String = value

    public companion object {
        /**
         * Version identifier for "new style" identity. `!` is an impossible value in base64 encoding, so we use
         * that to determine which version we're in.
         */
        public const val IDENTITY_VERSION_1: String = "!"

        /** The fields that should be integer values; they are sanity checked for integer-ness during decoding. */
        @JvmStatic
        public fun getIntegerFields(): Array<IdentityField> = arrayOf(
            LENGTH,
            OFFSET,
            FOOTER_OFFSET,
            PLAIN_LENGTH,
            PLAIN_OFFSET,
        )
    }
}
