package com.fsck.k9.controller

import com.fsck.k9.mailstore.AndroidSyncLocalStoreProvider
import com.fsck.k9.mailstore.AndroidSyncMessageListCacheProvider
import com.fsck.k9.mailstore.LocalStoreProvider
import com.fsck.k9.mailstore.SyncLocalStoreProvider
import com.fsck.k9.mailstore.SyncMessageListCacheProvider
import com.fsck.k9.notification.NotificationController
import net.thunderbird.feature.mail.message.list.LocalMessageUidPrefixProvider
import org.koin.core.qualifier.named
import org.koin.dsl.module

/**
 * The Android side of the sync engine wiring. The engine itself is wired by [syncControllerDiModule].
 */
internal val controllerDiModule = module {
    includes(syncControllerDiModule)

    single<SyncPolicy> { K9SyncPolicy() }
    single<ControllerThreadSetup> { AndroidControllerThreadSetup() }
    single<SyncNotifier> { get<NotificationController>() }
    single<SyncLocalStoreProvider> { AndroidSyncLocalStoreProvider(get<LocalStoreProvider>()) }
    single<SyncMessageListCacheProvider> { AndroidSyncMessageListCacheProvider() }

    // The pending command types live in :legacy:sync-commands and can't use DI themselves.
    single(named("pendingCommandUidPrefix"), createdAtStart = true) {
        val uidPrefixProvider = get<LocalMessageUidPrefixProvider>()
        localMessageUidPrefixProvider = { uidPrefixProvider.get() }
    }
}
