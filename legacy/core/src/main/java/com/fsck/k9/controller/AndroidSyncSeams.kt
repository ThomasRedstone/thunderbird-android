package com.fsck.k9.controller

import android.os.Process
import com.fsck.k9.K9
import com.fsck.k9.core.BuildConfig

internal class K9SyncPolicy : SyncPolicy {
    override val maxSendAttempts: Int = K9.MAX_SEND_ATTEMPTS
    override val manualWakeLockTimeoutMillis: Long = K9.MANUAL_WAKE_LOCK_TIMEOUT.toLong()
    override val identityHeader: String = K9.IDENTITY_HEADER
    override val isDebug: Boolean = BuildConfig.DEBUG
}

internal class AndroidControllerThreadSetup : ControllerThreadSetup {
    override fun onControllerThreadStart() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
    }
}
