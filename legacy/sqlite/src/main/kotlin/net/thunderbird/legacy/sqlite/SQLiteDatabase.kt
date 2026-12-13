package net.thunderbird.legacy.sqlite

/**
 * The subset of `android.database.sqlite.SQLiteDatabase` that the legacy message store uses.
 *
 * It lets the store's operations, which were written against the Android API, run unchanged on any platform.
 * [AndroidX SQLite][ConnectionSQLiteDatabase] backs it outside Android; the Android app wraps its framework database.
 */
@Suppress("TooManyFunctions", "LongParameterList")
interface SQLiteDatabase {
    fun query(
        table: String,
        columns: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        groupBy: String?,
        having: String?,
        orderBy: String?,
    ): Cursor = query(table, columns, selection, selectionArgs, groupBy, having, orderBy, limit = null)

    fun query(
        table: String,
        columns: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        groupBy: String?,
        having: String?,
        orderBy: String?,
        limit: String?,
    ): Cursor

    fun rawQuery(sql: String, selectionArgs: Array<String>?): Cursor

    /** Returns the row ID of the new row, or -1 if an error occurred. */
    fun insert(table: String, nullColumnHack: String?, values: ContentValues): Long

    fun insertOrThrow(table: String, nullColumnHack: String?, values: ContentValues): Long

    fun insertWithOnConflict(
        table: String,
        nullColumnHack: String?,
        initialValues: ContentValues,
        conflictAlgorithm: Int,
    ): Long

    /** Returns the row ID of the new row, or -1 if an error occurred. */
    fun replace(table: String, nullColumnHack: String?, initialValues: ContentValues): Long

    fun update(table: String, values: ContentValues, whereClause: String?, whereArgs: Array<String>?): Int

    fun delete(table: String, whereClause: String?, whereArgs: Array<String>?): Int

    fun execSQL(sql: String)

    fun execSQL(sql: String, bindArgs: Array<out Any?>)

    var version: Int

    companion object {
        const val CONFLICT_NONE = 0
        const val CONFLICT_ROLLBACK = 1
        const val CONFLICT_ABORT = 2
        const val CONFLICT_FAIL = 3
        const val CONFLICT_IGNORE = 4
        const val CONFLICT_REPLACE = 5
    }
}
