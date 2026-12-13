package net.thunderbird.feature.mail.message.composer.response

import com.fsck.k9.message.html.MessageHeaderLabels

/** The localized strings needed to quote a message. The Android resource provider implements it. */
public interface QuoteResources : MessageHeaderLabels {
    public fun messageHeaderSeparator(): String

    public fun replyHeader(sender: String): String

    public fun replyHeader(sender: String, sentDate: String): String
}
