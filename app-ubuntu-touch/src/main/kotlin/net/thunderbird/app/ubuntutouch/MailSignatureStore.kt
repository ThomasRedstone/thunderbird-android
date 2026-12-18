package net.thunderbird.app.ubuntutouch

import net.thunderbird.feature.account.AccountId

/**
 * The signature the old Ubuntu Touch signature screen saved for an account. Signatures now belong to an identity
 * ([UtIdentityStore]); this is read once, to seed an account's first identity, and is never written again.
 */
internal data class MailSignature(val text: String = "", val enabled: Boolean = false) {
    override fun toString(): String = "MailSignature(redacted)"
}

internal class MailSignatureStore(private val database: MailDatabase) {
    fun read(account: AccountId): MailSignature = database.query(
        "SELECT text,enabled FROM signatures WHERE account=?",
        account.toString(),
    ) {
        MailSignature(getText(0), getLong(1) != 0L)
    }.singleOrNull() ?: MailSignature()
}
