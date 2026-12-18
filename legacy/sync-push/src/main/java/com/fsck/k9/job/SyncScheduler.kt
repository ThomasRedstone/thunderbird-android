package com.fsck.k9.job

import net.thunderbird.core.android.account.LegacyAccount

/**
 * Schedules the periodic background mail check of an account. Android implements it with WorkManager.
 */
interface SyncScheduler {
    fun scheduleMailSync(account: LegacyAccount)

    fun cancelMailSync(account: LegacyAccount)

    fun cancelAllMailSync()
}
