package com.fsck.k9.controller.push

import com.fsck.k9.notification.PushNotificationState

/**
 * Shows the current push state to the user, e.g. in the foreground service notification on Android.
 */
internal interface PushStatusDisplay {
    var notificationState: PushNotificationState
}
