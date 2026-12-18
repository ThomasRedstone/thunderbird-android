package com.fsck.k9.controller.push

/**
 * Checks whether the app can schedule exact alarms.
 */
interface AlarmPermissionManager {
    /**
     * Checks whether the app can schedule exact alarms.
     *
     * If this method returns `false`, the app has to request the permission to schedule exact alarms.
     */
    fun canScheduleExactAlarms(): Boolean

    /**
     * Register a listener to be notified when the app was granted the permission to schedule exact alarms.
     */
    fun registerListener(listener: AlarmPermissionListener)

    /**
     * Unregister the listener registered via [registerListener].
     */
    fun unregisterListener()
}

/**
 * Listener that can be notified when the app was granted the permission to schedule exact alarms.
 *
 * Note: Currently Android stops (and potentially restarts) the app when the permission is revoked. So there's no
 * callback mechanism for the permission revocation case.
 */
fun interface AlarmPermissionListener {
    fun onAlarmPermissionGranted()
}
