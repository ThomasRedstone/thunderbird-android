package net.thunderbird.feature.notification.api.ui.action.icon

import net.thunderbird.feature.notification.api.ui.icon.NotificationIcon

// Hosts without Android resources show the application icon; see NotificationIcons.jvm.kt.
private val hostIcon = NotificationIcon(systemNotificationIcon = 0)

internal actual val NotificationActionIcons.Reply: NotificationIcon get() = hostIcon
internal actual val NotificationActionIcons.MarkAsRead: NotificationIcon get() = hostIcon
internal actual val NotificationActionIcons.Delete: NotificationIcon get() = hostIcon
internal actual val NotificationActionIcons.MarkAsSpam: NotificationIcon get() = hostIcon
internal actual val NotificationActionIcons.Archive: NotificationIcon get() = hostIcon
internal actual val NotificationActionIcons.UpdateServerSettings: NotificationIcon get() = hostIcon
internal actual val NotificationActionIcons.Retry: NotificationIcon get() = hostIcon
internal actual val NotificationActionIcons.DisablePushAction: NotificationIcon get() = hostIcon
