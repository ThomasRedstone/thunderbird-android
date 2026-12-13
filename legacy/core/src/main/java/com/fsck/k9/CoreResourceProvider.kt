package com.fsck.k9

import com.fsck.k9.message.html.MessageHeaderLabels
import com.fsck.k9.notification.PushNotificationState

interface CoreResourceProvider : MessageHeaderLabels {
    fun defaultIdentityDescription(): String

    fun contactDisplayNamePrefix(): String
    fun contactUnknownSender(): String
    fun contactUnknownRecipient(): String

    fun messageHeaderSeparator(): String

    fun userAgent(): String

    fun replyHeader(sender: String): String
    fun replyHeader(sender: String, sentDate: String): String

    fun searchUnifiedFoldersTitle(): String
    fun searchUnifiedFoldersDetail(): String
    fun pushNotificationText(notificationState: PushNotificationState): String
    fun pushNotificationInfoText(): String
    fun pushNotificationGrantAlarmPermissionText(): String
}
