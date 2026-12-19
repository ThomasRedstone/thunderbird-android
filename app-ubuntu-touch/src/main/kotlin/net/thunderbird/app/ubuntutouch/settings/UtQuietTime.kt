package net.thunderbird.app.ubuntutouch.settings

import com.fsck.k9.notification.isSuppressedByQuietTime
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import net.thunderbird.core.preference.LockScreenNotificationVisibility
import net.thunderbird.core.preference.notification.NOTIFICATION_PREFERENCE_DEFAULT_IS_NOTIFICATION_DURING_QUIET_TIME_ENABLED
import net.thunderbird.core.preference.notification.NOTIFICATION_PREFERENCE_DEFAULT_IS_QUIET_TIME_ENABLED
import net.thunderbird.core.preference.notification.NOTIFICATION_PREFERENCE_DEFAULT_QUIET_TIME_END
import net.thunderbird.core.preference.notification.NOTIFICATION_PREFERENCE_DEFAULT_QUIET_TIME_STARTS
import net.thunderbird.core.preference.notification.NotificationPreference

/**
 * Thunderbird's Quiet Time as the Ubuntu Touch file stores it, under Thunderbird's own keys, with Thunderbird's
 * defaults. [notificationsDuring] is `isNotificationDuringQuietTimeEnabled`: when it is false, notifications are
 * disabled inside the window (the Android "Disable notifications" switch).
 */
internal data class UtQuietTime(
    val enabled: Boolean = NOTIFICATION_PREFERENCE_DEFAULT_IS_QUIET_TIME_ENABLED,
    val starts: String = NOTIFICATION_PREFERENCE_DEFAULT_QUIET_TIME_STARTS,
    val ends: String = NOTIFICATION_PREFERENCE_DEFAULT_QUIET_TIME_END,
    val notificationsDuring: Boolean = NOTIFICATION_PREFERENCE_DEFAULT_IS_NOTIFICATION_DURING_QUIET_TIME_ENABLED,
)

internal fun notificationPreference(
    lockScreen: LockScreenNotificationVisibility,
    quietTime: UtQuietTime,
) = NotificationPreference(
    isQuietTimeEnabled = quietTime.enabled,
    quietTimeStarts = quietTime.starts,
    quietTimeEnds = quietTime.ends,
    isNotificationDuringQuietTimeEnabled = quietTime.notificationsDuring,
    lockScreenNotificationVisibility = lockScreen,
)

internal fun NotificationPreference.toQuietTime() = UtQuietTime(
    enabled = isQuietTimeEnabled,
    starts = quietTimeStarts,
    ends = quietTimeEnds,
    notificationsDuring = isNotificationDuringQuietTimeEnabled,
)

/** Whether this Quiet Time disables notifications at [clock]'s now. Thunderbird's own window check. */
@OptIn(ExperimentalTime::class)
internal fun UtQuietTime.suppressesAt(clock: Clock): Boolean = isSuppressedByQuietTime(
    isQuietTimeEnabled = enabled,
    isNotificationDuringQuietTimeEnabled = notificationsDuring,
    quietTimeStarts = starts,
    quietTimeEnds = ends,
    clock = clock,
)
