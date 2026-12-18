package net.thunderbird.app.ubuntutouch

import com.fsck.k9.controller.push.AlarmPermissionListener
import com.fsck.k9.controller.push.AlarmPermissionManager
import com.fsck.k9.controller.push.AutoSyncListener
import com.fsck.k9.controller.push.AutoSyncManager
import com.fsck.k9.controller.push.BootCompleteManager
import com.fsck.k9.controller.push.PushServiceManager

/**
 * Push start/stop. There is no Android-style foreground service on Ubuntu Touch; the hooks let the host start and
 * stop its own push runner (step 10), and the flags record the state the controller last asked for.
 */
internal class UtPushServiceManager(
    private val onStart: () -> Unit = {},
    private val onStop: () -> Unit = {},
) : PushServiceManager {
    @Volatile var isRequested = false
        private set

    @Volatile var isRunning = false
        private set

    override fun start() {
        isRequested = true
        onStart()
    }

    override fun stop() {
        isRequested = false
        onStop()
    }

    override fun setServiceStarted() {
        isRunning = true
    }

    override fun setServiceStopped() {
        isRunning = false
    }
}

/** Ubuntu Touch has no system-wide auto sync switch; background sync follows an app setting instead. */
internal class UtAutoSyncManager(autoSyncEnabled: Boolean = true) : AutoSyncManager {
    @Volatile private var listener: AutoSyncListener? = null

    @Volatile var autoSyncEnabled: Boolean = autoSyncEnabled
        set(value) {
            if (field == value) return
            field = value
            listener?.onAutoSyncChanged()
        }

    override val isAutoSyncDisabled: Boolean get() = !autoSyncEnabled

    override val respectSystemAutoSync: Boolean get() = true

    override fun registerListener(listener: AutoSyncListener) {
        this.listener = listener
    }

    override fun unregisterListener() {
        listener = null
    }
}

/** Ubuntu Touch has no boot receiver: apps are started by the user, so there is nothing to enable. */
internal class UtBootCompleteManager : BootCompleteManager {
    override fun enableReceiver() = Unit

    override fun disableReceiver() = Unit
}

/** Timers here are plain coroutines, not exact alarms, so no permission exists and it is always granted. */
internal class UtAlarmPermissionManager : AlarmPermissionManager {
    override fun canScheduleExactAlarms(): Boolean = true

    override fun registerListener(listener: AlarmPermissionListener) = Unit

    override fun unregisterListener() = Unit
}
