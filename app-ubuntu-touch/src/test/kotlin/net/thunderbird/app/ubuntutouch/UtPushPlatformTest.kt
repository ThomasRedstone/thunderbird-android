package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import com.fsck.k9.controller.push.AutoSyncListener
import org.junit.Test

class UtPushPlatformTest {
    @Test
    fun `auto sync follows the flag and notifies the registered listener`() {
        val manager = UtAutoSyncManager(autoSyncEnabled = true)
        var changes = 0
        assertThat(manager.isAutoSyncDisabled).isFalse()
        assertThat(manager.respectSystemAutoSync).isTrue()
        manager.registerListener(AutoSyncListener { changes++ })
        manager.autoSyncEnabled = false
        manager.autoSyncEnabled = false
        assertThat(manager.isAutoSyncDisabled).isTrue()
        assertThat(changes).isEqualTo(1)
        manager.unregisterListener()
        manager.autoSyncEnabled = true
        assertThat(changes).isEqualTo(1)
    }

    @Test
    fun `push service manager tracks requested and running state`() {
        val calls = mutableListOf<String>()
        val manager = UtPushServiceManager({ calls += "start" }, { calls += "stop" })
        manager.start()
        assertThat(manager.isRequested).isTrue()
        manager.setServiceStarted()
        assertThat(manager.isRunning).isTrue()
        manager.stop()
        manager.setServiceStopped()
        assertThat(manager.isRequested).isFalse()
        assertThat(manager.isRunning).isFalse()
        assertThat(calls).isEqualTo(listOf("start", "stop"))
    }

    @Test
    fun `alarm permission is always granted and boot receiver is a no-op`() {
        assertThat(UtAlarmPermissionManager().canScheduleExactAlarms()).isTrue()
        UtBootCompleteManager().apply {
            enableReceiver()
            disableReceiver()
        }
    }
}
