package com.fsck.k9.notification

enum class PushNotificationState {
    INITIALIZING,
    LISTENING,
    WAIT_BACKGROUND_SYNC,
    WAIT_NETWORK,
    ALARM_PERMISSION_MISSING,
}
