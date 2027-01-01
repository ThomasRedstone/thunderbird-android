package net.thunderbird.app.ubuntutouch.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import net.thunderbird.app.ubuntutouch.MailDatabase
import net.thunderbird.core.android.account.AccountDefaultsProvider
import net.thunderbird.feature.account.AccountId

/**
 * Per account mail check interval in minutes, in the unit and with the values of Thunderbird's
 * `automaticCheckIntervalMinutes` (`-1`, or anything up to 0, means never). Kept in a small side table created on
 * first use, so the versioned mail schema is untouched.
 * [UtSyncScheduler][net.thunderbird.app.ubuntutouch.UtSyncScheduler] reads it.
 */
internal class UtAccountSyncSettings(private val database: MailDatabase) {
    init {
        database.execute(
            "CREATE TABLE IF NOT EXISTS account_sync(" +
                "account TEXT PRIMARY KEY NOT NULL, interval_minutes INTEGER NOT NULL)",
        )
    }

    /**
     * Blocking; IO callers only. An account without a row (set up before the wizard stored its choice, or its choice
     * was not stored) checks on Thunderbird for Android's default, as a new account there does; a stored never stays.
     */
    fun intervalMinutes(id: AccountId): Int = database.query(
        "SELECT interval_minutes FROM account_sync WHERE account=?",
        id.toString(),
        read = { getLong(0).toInt() },
    ).firstOrNull() ?: AccountDefaultsProvider.DEFAULT_SYNC_INTERVAL

    private val revision = MutableStateFlow(0)

    /** Emits whenever an interval is stored, so the foreground timers can follow the setting. */
    val changes: StateFlow<Int> = revision.asStateFlow()

    fun setIntervalMinutes(id: AccountId, minutes: Int) {
        database.execute(
            """INSERT INTO account_sync(account,interval_minutes) VALUES(?,?)
                ON CONFLICT(account) DO UPDATE SET interval_minutes=excluded.interval_minutes""",
            id.toString(),
            minutes,
        )
        revision.update { it + 1 }
    }
}
