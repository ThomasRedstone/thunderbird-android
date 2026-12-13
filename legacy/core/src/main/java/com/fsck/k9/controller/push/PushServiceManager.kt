package com.fsck.k9.controller.push

/**
 * Manages starting and stopping the long-running push service of the host platform.
 */
internal interface PushServiceManager {
    fun start()

    fun stop()

    fun setServiceStarted()

    fun setServiceStopped()
}
