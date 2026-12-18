package net.thunderbird.app.ubuntutouch

import com.fsck.k9.controller.push.AlarmPermissionManager
import com.fsck.k9.controller.push.AutoSyncManager
import com.fsck.k9.controller.push.BootCompleteManager
import com.fsck.k9.controller.push.PushServiceManager
import net.thunderbird.core.android.network.ConnectivityManager
import org.koin.dsl.module

/**
 * Ubuntu Touch bindings for the sync-push platform interfaces. Not loaded by default: step 10 cuts the live sync
 * path over and adds this module then. [UtSyncScheduler] is not bound here because it needs the host's scope and
 * sync callback.
 */
internal val utSyncPlatformDiModule = module {
    single<ConnectivityManager> { UtConnectivity() }
    single<PushServiceManager> { UtPushServiceManager() }
    single<AutoSyncManager> { UtAutoSyncManager() }
    single<BootCompleteManager> { UtBootCompleteManager() }
    single<AlarmPermissionManager> { UtAlarmPermissionManager() }
}
