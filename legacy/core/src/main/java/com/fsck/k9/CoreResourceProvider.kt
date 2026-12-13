package com.fsck.k9

import com.fsck.k9.notification.PushNotificationState
import net.thunderbird.feature.mail.message.composer.response.QuoteResources

interface CoreResourceProvider : QuoteResources {
    fun defaultIdentityDescription(): String

    fun contactDisplayNamePrefix(): String
    fun contactUnknownSender(): String
    fun contactUnknownRecipient(): String

    fun userAgent(): String

    fun unifiedInboxTitle(): String
    fun unifiedInboxDetail(): String
    fun pushNotificationText(notificationState: PushNotificationState): String
    fun pushNotificationInfoText(): String
    fun pushNotificationGrantAlarmPermissionText(): String
}
