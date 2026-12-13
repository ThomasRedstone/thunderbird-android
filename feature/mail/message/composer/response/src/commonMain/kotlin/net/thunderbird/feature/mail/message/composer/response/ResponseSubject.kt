package net.thunderbird.feature.mail.message.composer.response

/**
 * Subject line rules for replies and forwards.
 *
 * Moved from `MessageCompose.processMessageToReplyTo` and `processMessageToForward`
 * (legacy/ui/legacy), which applied them inline to an Android `TextView`.
 */
public object ResponseSubject {
    /** German "Aw:" is dropped before the reply prefix is considered, as MessageCompose does. */
    private val LOCALIZED_REPLY_PREFIX = Regex("^AW[:\\s]\\s*", RegexOption.IGNORE_CASE)

    public fun reply(original: String?): String {
        if (original == null) return ""
        val subject = LOCALIZED_REPLY_PREFIX.replaceFirst(original, "")
        return if (subject.startsWith("re:", ignoreCase = true)) subject else "Re: $subject"
    }

    public fun forward(original: String?): String {
        if (original == null) return ""
        return if (original.startsWith("fwd:", ignoreCase = true)) original else "Fwd: $original"
    }
}
