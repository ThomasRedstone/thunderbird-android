package com.fsck.k9.controller.push

/**
 * Enables or disables the platform's "start on boot" hook that restarts push after a reboot.
 */
internal interface BootCompleteManager {
    fun enableReceiver()

    fun disableReceiver()
}
