package com.fsck.k9.controller.push

/**
 * Reports whether the system's auto sync setting allows background sync, and notifies about changes to it.
 */
internal interface AutoSyncManager {
    val isAutoSyncDisabled: Boolean

    val respectSystemAutoSync: Boolean

    fun registerListener(listener: AutoSyncListener)

    fun unregisterListener()
}

internal fun interface AutoSyncListener {
    fun onAutoSyncChanged()
}
