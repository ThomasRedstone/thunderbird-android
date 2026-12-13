package com.fsck.k9.ui.messageview

import com.fsck.k9.mail.Message
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.feature.mail.message.reader.api.domain.extractDisplayRecipients

/**
 * Extract recipient names from a message to display them in the message view.
 *
 * This class extracts up to [maxNumberOfDisplayRecipients] recipients from the message and converts them to their
 * display name using an [MessageViewRecipientFormatter].
 */
internal class DisplayRecipientsExtractor(
    private val recipientFormatter: MessageViewRecipientFormatter,
    private val maxNumberOfDisplayRecipients: Int,
) {
    fun extractDisplayRecipients(message: Message, account: LegacyAccount): DisplayRecipients {
        val result = extractDisplayRecipients(
            to = message.getRecipients(Message.RecipientType.TO).toList(),
            cc = message.getRecipients(Message.RecipientType.CC).toList(),
            bcc = message.getRecipients(Message.RecipientType.BCC).toList(),
            isIdentity = { address -> account.isAnIdentity(address) },
            identityName = { address -> recipientFormatter.getDisplayName(address, account) },
            displayName = { address -> recipientFormatter.getDisplayName(address, account) },
            maxNumberOfDisplayRecipients = maxNumberOfDisplayRecipients,
        )
        return DisplayRecipients(result.recipientNames, result.numberOfRecipients)
    }
}

internal data class DisplayRecipients(
    val recipientNames: List<CharSequence>,
    val numberOfRecipients: Int,
)
