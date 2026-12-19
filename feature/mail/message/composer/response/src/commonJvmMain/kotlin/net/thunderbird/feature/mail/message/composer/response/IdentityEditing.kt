package net.thunderbird.feature.mail.message.composer.response

import com.fsck.k9.mail.Address
import net.thunderbird.core.android.account.Identity

/**
 * The list operations of Thunderbird's `ManageIdentities` screen (edit, move up and down, make default, remove) as
 * pure functions over an account's identities. Index 0 is the default identity.
 */
public object IdentityList {
    /** An account always keeps at least one identity. */
    public fun <T> canRemove(identities: List<T>): Boolean = identities.size > 1

    public fun <T> remove(identities: List<T>, index: Int): List<T> =
        if (canRemove(identities) && index in identities.indices) {
            identities.filterIndexed { i, _ -> i != index }
        } else {
            identities
        }

    public fun <T> moveUp(identities: List<T>, index: Int): List<T> = swap(identities, index, index - 1)

    public fun <T> moveDown(identities: List<T>, index: Int): List<T> = swap(identities, index, index + 1)

    public fun <T> makeDefault(identities: List<T>, index: Int): List<T> =
        if (index in 1 until identities.size) {
            listOf(identities[index]) + identities.filterIndexed { i, _ -> i != index }
        } else {
            identities
        }

    /** Replaces the entry at [index], or appends [identity] when [index] is out of range (a new identity). */
    public fun <T> save(identities: List<T>, index: Int, identity: T): List<T> =
        if (index in identities.indices) {
            identities.mapIndexed { i, old -> if (i == index) identity else old }
        } else {
            identities + identity
        }

    private fun <T> swap(identities: List<T>, from: Int, to: Int): List<T> {
        if (from !in identities.indices || to !in identities.indices) return identities
        return identities.toMutableList().also {
            it[from] = identities[to]
            it[to] = identities[from]
        }
    }
}

/** What `EditIdentity` refuses to save: an address that is not valid, or a Reply-To list with an invalid entry. */
public enum class IdentityInputError { INVALID_EMAIL, INVALID_REPLY_TO }

public class IdentityInputValidator(private val validator: EmailAddressValidator = EmailAddressValidator()) {
    public fun validate(email: String, replyTo: String): IdentityInputError? = when {
        !validator.isValidAddressOnly(email.trim()) -> IdentityInputError.INVALID_EMAIL
        replyTo.isNotBlank() && !validReplyTo(replyTo) -> IdentityInputError.INVALID_REPLY_TO
        else -> null
    }

    private fun validReplyTo(text: String): Boolean {
        val parsed = Address.parse(text)
        return parsed.isNotEmpty() && parsed.all { validator.isValidAddressOnly(it.address) }
    }
}

/** The `From` and `Reply-To` addresses `MessageBuilder` takes from an identity. */
public fun Identity.fromAddress(): Address = Address(email.orEmpty(), name?.takeIf { it.isNotBlank() })

public fun Identity.replyToAddresses(): Array<Address> =
    replyTo?.takeIf { it.isNotBlank() }?.let { Address.parse(it) } ?: emptyArray()

/**
 * Appends an identity's plain-text signature to a message body, as `TextBodyBuilder` does when the identity has
 * "use signature" on. A body that already ends with the signature (a draft written before signatures moved here)
 * is left alone.
 */
public object IdentitySignature {
    public fun block(identity: Identity): String? {
        val text = identity.signature?.takeIf { identity.signatureUse && it.isNotBlank() } ?: return null
        return "-- \n" + text.replace("\r\n", "\n").replace('\r', '\n').trimEnd()
    }

    public fun appendTo(body: String, identity: Identity): String {
        val block = block(identity)
        if (block == null || body.trimEnd().endsWith(block)) return body
        return body.trimEnd('\n', ' ').let { if (it.isEmpty()) "\n\n$block" else "$it\n\n$block" }
    }

    /**
     * Puts the signature between what the user wrote and the quoted original that starts at [quoteStart], as
     * `TextBodyBuilder` does when the account has "signature before quoted text" on and the reply is above the quote.
     */
    public fun insertBeforeQuote(body: String, identity: Identity, quoteStart: Int): String {
        val block = block(identity)
        if (block == null || quoteStart !in 0..body.length || body.contains(block)) return body
        val reply = body.substring(0, quoteStart).trimEnd('\n', ' ')
        val quote = body.substring(quoteStart)
        return (if (reply.isEmpty()) "\n\n" else "$reply\n\n") + block + "\n\n" + quote
    }
}
