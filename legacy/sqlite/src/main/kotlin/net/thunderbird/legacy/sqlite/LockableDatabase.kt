package net.thunderbird.legacy.sqlite

import net.thunderbird.core.common.exception.MessagingException

/**
 * Serialized access to one store database, mirroring `com.fsck.k9.mailstore.LockableDatabase.execute`.
 */
fun interface LockableDatabase {
    /**
     * Runs [callback] with the open database, inside a transaction if [transactional] is `true`.
     */
    @Throws(MessagingException::class)
    fun <T> execute(transactional: Boolean, callback: DbCallback<T>): T

    fun interface DbCallback<T> {
        @Throws(MessagingException::class)
        fun doDbWork(db: SQLiteDatabase): T
    }
}
