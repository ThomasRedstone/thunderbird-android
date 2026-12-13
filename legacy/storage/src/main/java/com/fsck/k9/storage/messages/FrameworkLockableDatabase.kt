package com.fsck.k9.storage.messages

import net.thunderbird.legacy.sqlite.LockableDatabase
import com.fsck.k9.mailstore.LockableDatabase as AndroidLockableDatabase

/**
 * The shared store's [LockableDatabase] on Android's, keeping its locking, transactions and storage handling.
 */
class FrameworkLockableDatabase(private val database: AndroidLockableDatabase) : LockableDatabase {
    override fun <T> execute(transactional: Boolean, callback: LockableDatabase.DbCallback<T>): T {
        return database.execute(transactional) { db -> callback.doDbWork(FrameworkSQLiteDatabase(db)) }
    }
}
