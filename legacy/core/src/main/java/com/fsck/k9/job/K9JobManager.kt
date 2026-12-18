package com.fsck.k9.job

import androidx.work.WorkInfo
import kotlinx.coroutines.flow.Flow
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.android.account.LegacyAccountManager

private const val TAG = "K9JobManager"

class K9JobManager(
    private val accountManager: LegacyAccountManager,
    private val syncScheduler: SyncScheduler,
    private val syncDebugFileLogManager: FileLogLimitWorkManager,
    private val logger: Logger,
) {
    fun scheduleDebugLogLimit(contentUriString: String): Flow<WorkInfo?> {
        return syncDebugFileLogManager.scheduleFileLogTimeLimit(contentUriString)
    }

    fun cancelDebugLogLimit() {
        syncDebugFileLogManager.cancelFileLogTimeLimit()
    }

    fun scheduleAllMailJobs() {
        logger.verbose(tag = TAG) { "scheduling all jobs" }
        scheduleMailSync()
    }

    fun scheduleMailSync(account: LegacyAccount) {
        syncScheduler.cancelMailSync(account)
        syncScheduler.scheduleMailSync(account)
    }

    private fun scheduleMailSync() {
        cancelAllMailSyncJobs()

        accountManager.findAll().forEach { account ->
            syncScheduler.scheduleMailSync(account)
        }
    }

    private fun cancelAllMailSyncJobs() {
        logger.verbose(tag = TAG) { "canceling mail sync job" }
        syncScheduler.cancelAllMailSync()
    }
}
