package com.fsck.k9.controller.push

import com.fsck.k9.notification.PushNotificationManager
import org.koin.dsl.module

internal val controllerPushDiModule = module {
    single<PushEventHandler> { MessagingControllerPushEventHandler(messagingController = get()) }
    single<PushServiceManager> { AndroidPushServiceManager(context = get(), logger = get()) }
    single<BootCompleteManager> { AndroidBootCompleteManager(context = get(), logger = get()) }
    single<AutoSyncManager> { AndroidAutoSyncManager(context = get(), generalSettingsManager = get(), logger = get()) }
    single {
        AccountPushControllerFactory(
            backendManager = get(),
            pushEventHandler = get(),
            pushFolderTrackingRepository = get(),
            pushFoldersQueryRepository = get(),
            logger = get(),
        )
    }
    single {
        PushController(
            accountManager = get(),
            generalSettingsManager = get(),
            backendManager = get(),
            pushServiceManager = get(),
            bootCompleteManager = get(),
            autoSyncManager = get(),
            alarmPermissionManager = get(),
            pushStatusDisplay = get<PushNotificationManager>(),
            connectivityManager = get(),
            accountPushControllerFactory = get(),
            pushFolderTrackingRepository = get(),
            logger = get(),
        )
    }

    single<AlarmPermissionManager> { AlarmPermissionManager(context = get(), alarmManager = get(), logger = get()) }
}
