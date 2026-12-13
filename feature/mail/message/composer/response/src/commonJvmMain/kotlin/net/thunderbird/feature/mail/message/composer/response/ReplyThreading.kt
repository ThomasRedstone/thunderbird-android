package net.thunderbird.feature.mail.message.composer.response

import com.fsck.k9.mail.Message

/** The `In-Reply-To` and `References` header values a response should carry. */
public data class ReplyThreading(val inReplyTo: String, val references: String) {
    public companion object {
        /**
         * Moved from `MessageCompose.processMessageToReplyTo`. Returns null when the message has no Message-ID.
         * The existing references are joined without a separator, exactly as the Android code did.
         */
        @JvmStatic
        public fun forReply(message: Message): ReplyThreading? {
            val id = message.messageId?.takeIf { it.isNotEmpty() } ?: return null
            val refs = message.references
            val references = if (refs != null && refs.isNotEmpty()) refs.joinToString("") + " " + id else id
            return ReplyThreading(id, references)
        }

        /**
         * Moved from `MessageCompose.processMessageToForward`: like Thunderbird, only the forwarded message's
         * own ID is referenced. Returns null when the message has no Message-ID.
         */
        @JvmStatic
        public fun forForward(message: Message): ReplyThreading? {
            val id = message.messageId?.takeIf { it.isNotEmpty() } ?: return null
            return ReplyThreading(id, id)
        }
    }
}
