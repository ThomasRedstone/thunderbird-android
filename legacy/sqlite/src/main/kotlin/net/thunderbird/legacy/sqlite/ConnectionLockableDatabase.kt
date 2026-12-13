package net.thunderbird.legacy.sqlite

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * [LockableDatabase] on one AndroidX SQLite connection.
 *
 * Like the Android implementation, calls are serialized, and transactional calls nest: only the outermost one begins
 * and commits, and an exception anywhere inside rolls the whole transaction back.
 */
class ConnectionLockableDatabase(private val database: ConnectionSQLiteDatabase) : LockableDatabase, AutoCloseable {
    private val lock = ReentrantLock()
    private var transactionDepth = 0

    override fun <T> execute(transactional: Boolean, callback: LockableDatabase.DbCallback<T>): T = lock.withLock {
        if (!transactional || transactionDepth > 0) {
            if (!transactional) return callback.doDbWork(database)
            transactionDepth++
            try {
                return callback.doDbWork(database)
            } finally {
                transactionDepth--
            }
        }

        database.execSQL("BEGIN EXCLUSIVE TRANSACTION")
        transactionDepth++
        val result = try {
            callback.doDbWork(database)
        } catch (@Suppress("TooGenericExceptionCaught") e: Throwable) {
            transactionDepth--
            database.execSQL("ROLLBACK TRANSACTION")
            throw e
        }
        transactionDepth--
        database.execSQL("COMMIT TRANSACTION")
        result
    }

    override fun close() = lock.withLock {
        database.connection.close()
    }
}
