package com.fsck.k9.storage.messages

import android.database.sqlite.SQLiteDatabase as AndroidSQLiteDatabase
import net.thunderbird.legacy.sqlite.ContentValues
import net.thunderbird.legacy.sqlite.Cursor
import net.thunderbird.legacy.sqlite.SQLiteDatabase
import android.content.ContentValues as AndroidContentValues
import android.database.Cursor as AndroidCursor

/**
 * The shared store's [SQLiteDatabase] on Android's framework database, so the operations that moved to
 * `legacy/message-store` run on Android exactly as before.
 */
@Suppress("TooManyFunctions")
class FrameworkSQLiteDatabase(private val db: AndroidSQLiteDatabase) : SQLiteDatabase {
    override fun query(
        table: String,
        columns: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        groupBy: String?,
        having: String?,
        orderBy: String?,
        limit: String?,
    ): Cursor = FrameworkCursor(db.query(table, columns, selection, selectionArgs, groupBy, having, orderBy, limit))

    override fun rawQuery(sql: String, selectionArgs: Array<String>?): Cursor {
        return FrameworkCursor(db.rawQuery(sql, selectionArgs))
    }

    override fun insert(table: String, nullColumnHack: String?, values: ContentValues): Long {
        return db.insert(table, nullColumnHack, values.toAndroid())
    }

    override fun insertOrThrow(table: String, nullColumnHack: String?, values: ContentValues): Long {
        return db.insertOrThrow(table, nullColumnHack, values.toAndroid())
    }

    override fun insertWithOnConflict(
        table: String,
        nullColumnHack: String?,
        initialValues: ContentValues,
        conflictAlgorithm: Int,
    ): Long = db.insertWithOnConflict(table, nullColumnHack, initialValues.toAndroid(), conflictAlgorithm)

    override fun replace(table: String, nullColumnHack: String?, initialValues: ContentValues): Long {
        return db.replace(table, nullColumnHack, initialValues.toAndroid())
    }

    override fun update(table: String, values: ContentValues, whereClause: String?, whereArgs: Array<String>?): Int {
        return db.update(table, values.toAndroid(), whereClause, whereArgs)
    }

    override fun delete(table: String, whereClause: String?, whereArgs: Array<String>?): Int {
        return db.delete(table, whereClause, whereArgs)
    }

    override fun execSQL(sql: String) {
        db.execSQL(sql)
    }

    override fun execSQL(sql: String, bindArgs: Array<out Any?>) {
        db.execSQL(sql, bindArgs)
    }

    override var version: Int
        get() = db.version
        set(value) {
            db.version = value
        }
}

@Suppress("CyclomaticComplexMethod")
private fun ContentValues.toAndroid(): AndroidContentValues {
    val result = AndroidContentValues(size())
    for ((key, value) in valueSet()) {
        when (value) {
            null -> result.putNull(key)
            is String -> result.put(key, value)
            is Long -> result.put(key, value)
            is Int -> result.put(key, value)
            is Short -> result.put(key, value)
            is Byte -> result.put(key, value)
            is Double -> result.put(key, value)
            is Float -> result.put(key, value)
            is Boolean -> result.put(key, value)
            is ByteArray -> result.put(key, value)
            else -> error("Unsupported value type for column $key")
        }
    }
    return result
}

@Suppress("TooManyFunctions")
private class FrameworkCursor(private val cursor: AndroidCursor) : Cursor {
    override val count: Int get() = cursor.count
    override val position: Int get() = cursor.position
    override val columnNames: Array<String> get() = cursor.columnNames

    override fun moveToFirst() = cursor.moveToFirst()
    override fun moveToNext() = cursor.moveToNext()
    override fun moveToPosition(position: Int) = cursor.moveToPosition(position)
    override fun getColumnIndex(columnName: String) = cursor.getColumnIndex(columnName)
    override fun getColumnIndexOrThrow(columnName: String) = cursor.getColumnIndexOrThrow(columnName)
    override fun isNull(columnIndex: Int) = cursor.isNull(columnIndex)
    override fun getString(columnIndex: Int): String? = cursor.getString(columnIndex)
    override fun getInt(columnIndex: Int) = cursor.getInt(columnIndex)
    override fun getLong(columnIndex: Int) = cursor.getLong(columnIndex)
    override fun getDouble(columnIndex: Int) = cursor.getDouble(columnIndex)
    override fun getBlob(columnIndex: Int): ByteArray? = cursor.getBlob(columnIndex)
    override fun close() = cursor.close()
}
