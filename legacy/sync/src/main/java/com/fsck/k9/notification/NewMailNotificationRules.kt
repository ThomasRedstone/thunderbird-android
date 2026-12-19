package com.fsck.k9.notification

import com.fsck.k9.QuietTimeChecker
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import net.thunderbird.components.core.logging.Logger

private const val TAG = "NewMailNotificationRules"

/** The account settings that decide whether new mail is announced (Thunderbird's per account notification settings). */
data class NewMailAccountRules(
    val isNotifyNewMail: Boolean,
    val isNotifySelfNewMail: Boolean,
    val isNotifyContactsMailOnly: Boolean,
    val isIgnoreChatMessages: Boolean,
)

/** What the rules need to know about one new message. The contact lookup is lazy: only asked when it can matter. */
class NewMailCandidate(
    val isFolderVisible: Boolean,
    val isFolderNotificationsEnabled: Boolean,
    val isOld: Boolean,
    val isSeen: Boolean,
    val isChatMessage: Boolean,
    val isFromOwnIdentity: Boolean,
    val isFromKnownContact: () -> Boolean,
)

/**
 * Thunderbird's decision whether new mail is announced, shared by Android ([K9NotificationStrategy]) and Ubuntu
 * Touch. Same checks in the same order; each refusal is logged.
 */
class NewMailNotificationRules(private val logger: Logger) {
    @Suppress("ReturnCount", "CyclomaticComplexMethod")
    fun shouldNotify(account: NewMailAccountRules, message: NewMailCandidate): Boolean {
        if (!account.isNotifyNewMail) return refuse("Notifications are disabled")
        if (!message.isFolderVisible) return refuse("Message is in folder not being displayed")
        if (!message.isFolderNotificationsEnabled) return refuse("Notifications are not enabled for this folder")
        if (message.isOld) return refuse("Message is old")
        if (message.isSeen) return refuse("Message is marked as read")
        if (account.isIgnoreChatMessages && message.isChatMessage) {
            return refuse("Notifications for chat messages are disabled")
        }
        if (!account.isNotifySelfNewMail && message.isFromOwnIdentity) {
            return refuse("Notifications for messages from yourself are disabled")
        }
        if (account.isNotifyContactsMailOnly && !message.isFromKnownContact()) {
            return refuse("Message is not from a known contact")
        }
        return true
    }

    private fun refuse(reason: String): Boolean {
        logger.verbose(tag = TAG) { "No notification: $reason" }
        return false
    }
}

/**
 * Whether Quiet Time currently suppresses notifications: Quiet Time is on, [clock] says now is inside the window
 * (which may run across midnight) and the user chose to disable notifications, not only sound and vibration.
 * A window that cannot be read suppresses nothing.
 */
@OptIn(ExperimentalTime::class)
fun isSuppressedByQuietTime(
    isQuietTimeEnabled: Boolean,
    isNotificationDuringQuietTimeEnabled: Boolean,
    quietTimeStarts: String,
    quietTimeEnds: String,
    clock: Clock,
): Boolean {
    if (!isQuietTimeEnabled || isNotificationDuringQuietTimeEnabled) return false
    return try {
        QuietTimeChecker(clock, quietTimeStarts, quietTimeEnds).isQuietTime
    } catch (@Suppress("SwallowedException", "TooGenericExceptionCaught") e: IndexOutOfBoundsException) {
        false
    } catch (@Suppress("SwallowedException") e: NumberFormatException) {
        false
    }
}
