package com.fsck.k9.controller

/**
 * Tunables and build flags the sync engine reads. Android implements this from `K9` and `BuildConfig`; other hosts
 * supply their own.
 */
interface SyncPolicy {
    val maxSendAttempts: Int
    val manualWakeLockTimeoutMillis: Long
    val identityHeader: String
    val isDebug: Boolean
}

/**
 * Runs on the controller's worker thread before it starts taking commands, e.g. to lower the thread priority.
 */
fun interface ControllerThreadSetup {
    fun onControllerThreadStart()
}
