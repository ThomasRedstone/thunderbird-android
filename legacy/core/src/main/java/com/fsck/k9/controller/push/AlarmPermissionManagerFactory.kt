package com.fsck.k9.controller.push

import android.app.AlarmManager
import android.content.Context
import android.os.Build
import net.thunderbird.components.core.logging.Logger

/**
 * Factory method to create an Android API-specific instance of [AlarmPermissionManager].
 */
internal fun AlarmPermissionManager(
    context: Context,
    alarmManager: AlarmManager,
    logger: Logger,
): AlarmPermissionManager {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        AlarmPermissionManagerApi31(context, alarmManager, logger)
    } else {
        AlarmPermissionManagerApi21()
    }
}
