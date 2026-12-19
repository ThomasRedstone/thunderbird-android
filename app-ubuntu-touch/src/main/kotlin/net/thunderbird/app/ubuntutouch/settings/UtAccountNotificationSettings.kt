package net.thunderbird.app.ubuntutouch.settings

import net.thunderbird.app.ubuntutouch.MailDatabase
import net.thunderbird.app.ubuntutouch.NotifiedCounts
import net.thunderbird.feature.account.AccountId

/**
 * Per account notification state, in small side tables created on first use like [UtAccountSyncSettings].
 *
 * [isEnabled] is Thunderbird's account setting "New mail notifications" (`isNotifyNewMail`); accounts never
 * configured notify, as in Thunderbird's account defaults. The [NotifiedCounts] part remembers what each account has
 * posted so the launcher emblem total survives a restart.
 */
internal class UtAccountNotificationSettings(private val database: MailDatabase) : NotifiedCounts {
    init {
        database.execute(
            "CREATE TABLE IF NOT EXISTS account_notify(" +
                "account TEXT PRIMARY KEY NOT NULL, enabled INTEGER NOT NULL)",
        )
        database.execute(
            "CREATE TABLE IF NOT EXISTS account_notify_self(" +
                "account TEXT PRIMARY KEY NOT NULL, enabled INTEGER NOT NULL)",
        )
        database.execute(
            "CREATE TABLE IF NOT EXISTS account_push_content(" +
                "account TEXT PRIMARY KEY NOT NULL, enabled INTEGER NOT NULL)",
        )
        database.execute(
            "CREATE TABLE IF NOT EXISTS account_notified(" +
                "account TEXT PRIMARY KEY NOT NULL, count INTEGER NOT NULL)",
        )
    }

    /** Blocking; IO callers only. */
    fun isEnabled(id: AccountId): Boolean =
        database.query("SELECT enabled FROM account_notify WHERE account=?", id.toString(), read = { getLong(0) })
            .firstOrNull()?.let { it != 0L } ?: true

    fun setEnabled(id: AccountId, enabled: Boolean) {
        database.execute(
            """INSERT INTO account_notify(account,enabled) VALUES(?,?)
                ON CONFLICT(account) DO UPDATE SET enabled=excluded.enabled""",
            id.toString(),
            if (enabled) 1 else 0,
        )
    }

    /**
     * Thunderbird's account setting "Include outgoing mail" (`isNotifySelfNewMail`): whether mail from one of the
     * account's own addresses is announced. On unless turned off, as in Thunderbird. Blocking; IO callers only.
     */
    fun notifiesForOwnMessages(id: AccountId): Boolean =
        database.query("SELECT enabled FROM account_notify_self WHERE account=?", id.toString(), read = { getLong(0) })
            .firstOrNull()?.let { it != 0L } ?: true

    fun setNotifiesForOwnMessages(id: AccountId, enabled: Boolean) {
        database.execute(
            """INSERT INTO account_notify_self(account,enabled) VALUES(?,?)
                ON CONFLICT(account) DO UPDATE SET enabled=excluded.enabled""",
            id.toString(),
            if (enabled) 1 else 0,
        )
    }

    /**
     * "Show sender and subject in push notifications". Off unless turned on: the relay only puts them in the
     * (end to end encrypted) push for accounts where this is on.
     */
    fun showsPushContent(id: AccountId): Boolean = pushContentChoices()[id.toString()] == true

    /** Every account's choice, by account id string, for the relay registration. Blocking; IO callers only. */
    fun pushContentChoices(): Map<String, Boolean> = database.query(
        "SELECT account, enabled FROM account_push_content",
        read = { getText(0) to (getLong(1) != 0L) },
    ).toMap()

    fun setShowsPushContent(id: AccountId, enabled: Boolean) {
        database.execute(
            """INSERT INTO account_push_content(account,enabled) VALUES(?,?)
                ON CONFLICT(account) DO UPDATE SET enabled=excluded.enabled""",
            id.toString(),
            if (enabled) 1 else 0,
        )
    }

    override fun load(): Map<String, Int> = database.query(
        "SELECT account, count FROM account_notified",
        read = { getText(0) to getLong(1).toInt() },
    ).toMap()

    override fun set(account: String, count: Int) {
        database.execute(
            """INSERT INTO account_notified(account,count) VALUES(?,?)
                ON CONFLICT(account) DO UPDATE SET count=excluded.count""",
            account,
            count,
        )
    }

    override fun remove(account: String) {
        database.execute("DELETE FROM account_notified WHERE account=?", account)
    }
}
