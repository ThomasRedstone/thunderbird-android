package com.fsck.k9.controller.push

import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.preference.BackgroundOps
import net.thunderbird.core.preference.GeneralSettingsManager

private const val TAG = "AutoSyncManager"

/**
 * Android implementation of [AutoSyncManager]. Listens for changes to the system's auto sync setting.
 */
internal class AndroidAutoSyncManager(
    private val context: Context,
    private val generalSettingsManager: GeneralSettingsManager,
    private val logger: Logger,
) : AutoSyncManager {
    override val isAutoSyncDisabled: Boolean
        get() = respectSystemAutoSync && !ContentResolver.getMasterSyncAutomatically()

    override val respectSystemAutoSync: Boolean
        get() = generalSettingsManager.getConfig().network.backgroundOps == BackgroundOps.WHEN_CHECKED_AUTO_SYNC

    private var isRegistered = false
    private var listener: AutoSyncListener? = null

    private val intentFilter = IntentFilter().apply {
        addAction("com.android.sync.SYNC_CONN_STATUS_CHANGED")
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            val listener = synchronized(this@AndroidAutoSyncManager) { listener }
            listener?.onAutoSyncChanged()
        }
    }

    @Synchronized
    override fun registerListener(listener: AutoSyncListener) {
        if (!isRegistered) {
            logger.verbose(tag = TAG) { "Registering auto sync listener" }
            isRegistered = true
            this.listener = listener
            ContextCompat.registerReceiver(context, receiver, intentFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }

    @Synchronized
    override fun unregisterListener() {
        if (isRegistered) {
            logger.verbose(tag = TAG) { "Unregistering auto sync listener" }
            isRegistered = false
            context.unregisterReceiver(receiver)
        }
    }
}
