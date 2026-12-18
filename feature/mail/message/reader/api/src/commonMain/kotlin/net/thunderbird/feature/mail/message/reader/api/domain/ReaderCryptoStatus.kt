package net.thunderbird.feature.mail.message.reader.api.domain

/** How the status chip is coloured; Android maps these to its `openpgp_*` theme attributes. */
enum class ReaderCryptoTone { Grey, Black, Blue, Orange, Green, Red }

/**
 * The status model behind Thunderbird's encryption/signature chip, moved from the Android
 * `MessageCryptoDisplayStatus` (which keeps its resource ids and the OpenPGP result mapping). Names match one to one.
 */
enum class ReaderCryptoStatus(val tone: ReaderCryptoTone, val isEnabled: Boolean = true) {
    LOADING(ReaderCryptoTone.Grey, isEnabled = false),
    CANCELLED(ReaderCryptoTone.Black),
    DISABLED(ReaderCryptoTone.Grey, isEnabled = false),
    UNENCRYPTED_SIGN_ERROR(ReaderCryptoTone.Grey),
    INCOMPLETE_SIGNED(ReaderCryptoTone.Black),
    UNENCRYPTED_SIGN_VERIFIED(ReaderCryptoTone.Blue),
    UNENCRYPTED_SIGN_UNVERIFIED(ReaderCryptoTone.Blue),
    UNENCRYPTED_SIGN_UNKNOWN(ReaderCryptoTone.Orange),
    UNENCRYPTED_SIGN_MISMATCH(ReaderCryptoTone.Grey),
    UNENCRYPTED_SIGN_EXPIRED(ReaderCryptoTone.Grey),
    UNENCRYPTED_SIGN_REVOKED(ReaderCryptoTone.Grey),
    UNENCRYPTED_SIGN_INSECURE(ReaderCryptoTone.Grey),
    ENCRYPTED_SIGN_VERIFIED(ReaderCryptoTone.Green),
    ENCRYPTED_SIGN_UNVERIFIED(ReaderCryptoTone.Green),
    ENCRYPTED_SIGN_UNKNOWN(ReaderCryptoTone.Orange),
    ENCRYPTED_SIGN_MISMATCH(ReaderCryptoTone.Grey),
    ENCRYPTED_SIGN_EXPIRED(ReaderCryptoTone.Grey),
    ENCRYPTED_SIGN_REVOKED(ReaderCryptoTone.Grey),
    ENCRYPTED_SIGN_INSECURE(ReaderCryptoTone.Grey),
    ENCRYPTED_SIGN_ERROR(ReaderCryptoTone.Grey),
    ENCRYPTED_INSECURE(ReaderCryptoTone.Red),
    ENCRYPTED_UNSIGNED(ReaderCryptoTone.Grey),
    ENCRYPTED_ERROR(ReaderCryptoTone.Red),
    INCOMPLETE_ENCRYPTED(ReaderCryptoTone.Black),
    ENCRYPTED_NO_PROVIDER(ReaderCryptoTone.Red),
    UNSUPPORTED_ENCRYPTED(ReaderCryptoTone.Red),
    UNSUPPORTED_SIGNED(ReaderCryptoTone.Grey),
    ;

    fun hasAssociatedKey(): Boolean = this in WITH_KEY

    val isUnknownKey: Boolean get() = this == ENCRYPTED_SIGN_UNKNOWN || this == UNENCRYPTED_SIGN_UNKNOWN

    /** Short chip text for hosts without Android string resources. */
    val chipText: String
        get() = when (this) {
            LOADING, DISABLED -> ""
            CANCELLED, INCOMPLETE_SIGNED, INCOMPLETE_ENCRYPTED -> "Not checked"
            UNENCRYPTED_SIGN_VERIFIED, UNENCRYPTED_SIGN_UNVERIFIED -> "Signed"
            ENCRYPTED_SIGN_VERIFIED, ENCRYPTED_SIGN_UNVERIFIED -> "Encrypted and signed"
            ENCRYPTED_UNSIGNED -> "Encrypted, not signed"
            ENCRYPTED_INSECURE, ENCRYPTED_ERROR, ENCRYPTED_NO_PROVIDER, UNSUPPORTED_ENCRYPTED -> "Encryption problem"
            UNSUPPORTED_SIGNED -> "Unsupported signature"
            else -> if (name.startsWith("ENCRYPTED")) "Encrypted, signature problem" else "Signature problem"
        }

    private companion object {
        val WITH_KEY = setOf(
            ENCRYPTED_SIGN_VERIFIED,
            ENCRYPTED_SIGN_UNVERIFIED,
            ENCRYPTED_SIGN_MISMATCH,
            ENCRYPTED_SIGN_EXPIRED,
            ENCRYPTED_SIGN_REVOKED,
            ENCRYPTED_SIGN_INSECURE,
            UNENCRYPTED_SIGN_VERIFIED,
            UNENCRYPTED_SIGN_UNVERIFIED,
            UNENCRYPTED_SIGN_MISMATCH,
            UNENCRYPTED_SIGN_EXPIRED,
            UNENCRYPTED_SIGN_REVOKED,
            UNENCRYPTED_SIGN_INSECURE,
        )
    }
}
