package net.thunderbird.feature.mail.message.composer.response

import com.fsck.k9.mail.Address
import com.fsck.k9.mail.Message
import com.fsck.k9.mail.Message.RecipientType
import net.thunderbird.core.android.account.LegacyAccount

/**
 * Finds the addresses a reply or reply-all to a message should go to.
 *
 * Moved from `com.fsck.k9.helper.ReplyToParser`. `List-Post` parsing needs Android's `Uri`, so the host
 * supplies it through [ListPostAddresses].
 */
public class ReplyToParser(private val listPostAddresses: ListPostAddresses) {

    public fun getRecipientsToReplyTo(message: Message, account: LegacyAccount): ReplyToAddresses =
        getRecipientsToReplyTo(message, account.asIdentityMatcher())

    public fun getRecipientsToReplyAllTo(message: Message, account: LegacyAccount): ReplyToAddresses =
        getRecipientsToReplyAllTo(message, account.asIdentityMatcher())

    public fun getRecipientsToReplyTo(message: Message, account: IdentityMatcher): ReplyToAddresses {
        val replyToAddresses = message.replyTo
        val listPost = listPostAddresses.of(message)

        var candidateAddress: Array<Address> = when {
            replyToAddresses.isNotEmpty() -> replyToAddresses
            listPost.isNotEmpty() -> listPost
            else -> message.from
        }

        if (account.isAnyIdentity(candidateAddress)) {
            candidateAddress = message.getRecipients(RecipientType.TO)
        }

        return ReplyToAddresses(candidateAddress)
    }

    public fun getRecipientsToReplyAllTo(message: Message, account: IdentityMatcher): ReplyToAddresses {
        val replyToAddresses = getRecipientsToReplyTo(message, account).to.toList()

        val alreadyAddedAddresses = HashSet(replyToAddresses)
        val toAddresses = ArrayList(replyToAddresses)
        val ccAddresses = ArrayList<Address>()

        for (address in message.from) {
            if (address !in alreadyAddedAddresses && !account.isAnIdentity(address)) {
                toAddresses.add(address)
                alreadyAddedAddresses.add(address)
            }
        }

        for (address in message.getRecipients(RecipientType.TO)) {
            if (address !in alreadyAddedAddresses && !account.isAnIdentity(address)) {
                toAddresses.add(address)
                alreadyAddedAddresses.add(address)
            }
        }

        for (address in message.getRecipients(RecipientType.CC)) {
            if (address !in alreadyAddedAddresses && !account.isAnIdentity(address)) {
                ccAddresses.add(address)
                alreadyAddedAddresses.add(address)
            }
        }

        return ReplyToAddresses(toAddresses, ccAddresses)
    }

    public class ReplyToAddresses {
        @JvmField
        public val to: Array<Address>

        @JvmField
        public val cc: Array<Address>

        public constructor(toAddresses: List<Address>, ccAddresses: List<Address>) {
            to = toAddresses.toTypedArray()
            cc = ccAddresses.toTypedArray()
        }

        public constructor(toAddresses: Array<Address>) {
            to = toAddresses
            cc = emptyArray()
        }
    }
}

/** Extracts the `List-Post` addresses of a message (RFC 2369). Android implements it with `ListHeaders`. */
public fun interface ListPostAddresses {
    public fun of(message: Message): Array<Address>
}

/** Tells whether an address is one of the user's own, so hosts without a [LegacyAccount] can use the parser. */
public interface IdentityMatcher {
    public fun isAnIdentity(address: Address): Boolean
    public fun isAnyIdentity(addresses: Array<Address>): Boolean = addresses.any(::isAnIdentity)
}

private fun LegacyAccount.asIdentityMatcher() = object : IdentityMatcher {
    override fun isAnIdentity(address: Address) = this@asIdentityMatcher.isAnIdentity(address)
    override fun isAnyIdentity(addresses: Array<Address>) = this@asIdentityMatcher.isAnIdentity(addresses)
}
