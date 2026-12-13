package com.fsck.k9.storage.messages

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.fsck.k9.storage.StoreSchema
import net.thunderbird.legacy.sqlite.ConnectionSQLiteDatabase

/**
 * An in-memory account database with the current message store schema, the JVM counterpart of the Robolectric
 * `createDatabase()` in legacy/storage.
 */
fun createDatabase(): ConnectionSQLiteDatabase {
    val database = ConnectionSQLiteDatabase(BundledSQLiteDriver().open(":memory:"))
    StoreSchema.createFromScratch(database)
    database.version = StoreSchema.DB_VERSION
    return database
}

fun ConnectionSQLiteDatabase.close() {
    connection.close()
}
