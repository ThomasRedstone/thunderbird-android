package net.thunderbird.feature.notification.api.ui.icon

/**
 * Hosts without Android resources (Ubuntu Touch) show the application's own icon, so every notification uses
 * this placeholder. It only satisfies [NotificationIcon]'s "at least one icon" rule.
 */
private val hostIcon = NotificationIcon(systemNotificationIcon = 0)

internal actual val NotificationIcons.AlarmPermissionMissing: NotificationIcon get() = hostIcon
internal actual val NotificationIcons.AuthenticationError: NotificationIcon get() = hostIcon
internal actual val NotificationIcons.CertificateError: NotificationIcon get() = hostIcon
internal actual val NotificationIcons.FailedToCreate: NotificationIcon get() = hostIcon
internal actual val NotificationIcons.MailFetching: NotificationIcon get() = hostIcon
internal actual val NotificationIcons.MailSending: NotificationIcon get() = hostIcon
internal actual val NotificationIcons.MailSendFailed: NotificationIcon get() = hostIcon
internal actual val NotificationIcons.NewMailSingleMail: NotificationIcon get() = hostIcon
internal actual val NotificationIcons.NewMailSummaryMail: NotificationIcon get() = hostIcon
internal actual val NotificationIcons.PushServiceInitializing: NotificationIcon get() = hostIcon
internal actual val NotificationIcons.PushServiceListening: NotificationIcon get() = hostIcon
internal actual val NotificationIcons.PushServiceWaitBackgroundSync: NotificationIcon get() = hostIcon
internal actual val NotificationIcons.PushServiceWaitNetwork: NotificationIcon get() = hostIcon

internal const val ERROR_MESSAGE = "Can't send notifications from a jvm library. Use android library or app instead."
