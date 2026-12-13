package net.thunderbird.legacy.sqlite

import androidx.sqlite.SQLITE_DATA_BLOB
import androidx.sqlite.SQLITE_DATA_FLOAT
import androidx.sqlite.SQLITE_DATA_INTEGER
import androidx.sqlite.SQLITE_DATA_NULL
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteException
import androidx.sqlite.SQLiteStatement

/**
 * [SQLiteDatabase] on an AndroidX [SQLiteConnection], building the same SQL as the Android framework does for each
 * call. Not thread-safe: callers go through [ConnectionLockableDatabase].
 */
@Suppress("TooManyFunctions")
class ConnectionSQLiteDatabase(val connection: SQLiteConnection) : SQLiteDatabase {
    override fun query(
        table: String,
        columns: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        groupBy: String?,
        having: String?,
        orderBy: String?,
        limit: String?,
    ): Cursor {
        val sql = buildString {
            append("SELECT ")
            append(if (columns.isNullOrEmpty()) "*" else columns.joinToString(", "))
            append(" FROM ").append(table)
            appendClause(" WHERE ", selection)
            appendClause(" GROUP BY ", groupBy)
            appendClause(" HAVING ", having)
            appendClause(" ORDER BY ", orderBy)
            appendClause(" LIMIT ", limit)
        }
        return rawQuery(sql, selectionArgs)
    }

    override fun rawQuery(sql: String, selectionArgs: Array<String>?): Cursor {
        return connection.prepare(sql).use { statement ->
            selectionArgs?.forEachIndexed { index, value -> statement.bindText(index + 1, value) }
            MaterializedCursor.read(statement)
        }
    }

    override fun insert(table: String, nullColumnHack: String?, values: ContentValues): Long {
        return try {
            insertWithOnConflict(table, nullColumnHack, values, SQLiteDatabase.CONFLICT_NONE)
        } catch (@Suppress("SwallowedException") e: SQLiteException) {
            // Android logs the error and returns -1 here.
            -1
        }
    }

    override fun insertOrThrow(table: String, nullColumnHack: String?, values: ContentValues): Long {
        return insertWithOnConflict(table, nullColumnHack, values, SQLiteDatabase.CONFLICT_NONE)
    }

    override fun replace(table: String, nullColumnHack: String?, initialValues: ContentValues): Long {
        return try {
            insertWithOnConflict(table, nullColumnHack, initialValues, SQLiteDatabase.CONFLICT_REPLACE)
        } catch (@Suppress("SwallowedException") e: SQLiteException) {
            // Android logs the error and returns -1 here.
            -1
        }
    }

    override fun insertWithOnConflict(
        table: String,
        nullColumnHack: String?,
        initialValues: ContentValues,
        conflictAlgorithm: Int,
    ): Long {
        val entries = initialValues.valueSet().toList()
        val sql = buildString {
            append("INSERT").append(CONFLICT_VALUES[conflictAlgorithm]).append(" INTO ").append(table).append('(')
            if (entries.isEmpty()) {
                append(nullColumnHack).append(") VALUES (NULL)")
            } else {
                append(entries.joinToString(",") { it.key })
                append(") VALUES (")
                append(entries.joinToString(",") { "?" })
                append(')')
            }
        }
        connection.prepare(sql).use { statement ->
            entries.forEachIndexed { index, entry -> statement.bindValue(index + 1, entry.value) }
            statement.step()
        }
        return if (changes() > 0) singleLong("SELECT last_insert_rowid()") else -1
    }

    override fun update(table: String, values: ContentValues, whereClause: String?, whereArgs: Array<String>?): Int {
        val entries = values.valueSet().toList()
        require(entries.isNotEmpty()) { "Empty values" }
        val sql = buildString {
            append("UPDATE ").append(table).append(" SET ")
            append(entries.joinToString(",") { "${it.key}=?" })
            appendClause(" WHERE ", whereClause)
        }
        connection.prepare(sql).use { statement ->
            entries.forEachIndexed { index, entry -> statement.bindValue(index + 1, entry.value) }
            whereArgs?.forEachIndexed { index, value -> statement.bindText(entries.size + index + 1, value) }
            statement.step()
        }
        return changes()
    }

    override fun delete(table: String, whereClause: String?, whereArgs: Array<String>?): Int {
        val sql = "DELETE FROM $table" + if (whereClause.isNullOrEmpty()) "" else " WHERE $whereClause"
        connection.prepare(sql).use { statement ->
            whereArgs?.forEachIndexed { index, value -> statement.bindText(index + 1, value) }
            statement.step()
        }
        return changes()
    }

    override fun execSQL(sql: String) {
        connection.prepare(sql).use { statement ->
            stepToEnd(statement)
        }
    }

    override fun execSQL(sql: String, bindArgs: Array<out Any?>) {
        connection.prepare(sql).use { statement ->
            bindArgs.forEachIndexed { index, value -> statement.bindValue(index + 1, value) }
            stepToEnd(statement)
        }
    }

    private fun stepToEnd(statement: SQLiteStatement) {
        var hasRow = statement.step()
        while (hasRow) hasRow = statement.step()
    }

    override var version: Int
        get() = singleLong("PRAGMA user_version").toInt()
        set(value) {
            execSQL("PRAGMA user_version = $value")
        }

    private fun changes(): Int = singleLong("SELECT changes()").toInt()

    private fun singleLong(sql: String): Long {
        return connection.prepare(sql).use { statement ->
            statement.step()
            statement.getLong(0)
        }
    }

    private fun StringBuilder.appendClause(name: String, clause: String?) {
        if (!clause.isNullOrEmpty()) append(name).append(clause)
    }

    private companion object {
        val CONFLICT_VALUES = arrayOf("", " OR ROLLBACK", " OR ABORT", " OR FAIL", " OR IGNORE", " OR REPLACE")
    }
}

internal fun SQLiteStatement.bindValue(index: Int, value: Any?) {
    when (value) {
        null -> bindNull(index)
        is String -> bindText(index, value)
        is Long -> bindLong(index, value)
        is Int -> bindLong(index, value.toLong())
        is Short -> bindLong(index, value.toLong())
        is Byte -> bindLong(index, value.toLong())
        is Boolean -> bindLong(index, if (value) 1 else 0)
        is Double -> bindDouble(index, value)
        is Float -> bindDouble(index, value.toDouble())
        is ByteArray -> bindBlob(index, value)
        else -> bindText(index, value.toString())
    }
}

/**
 * A cursor over rows read in full when the query ran, which gives it a [count] like an Android cursor.
 */
@Suppress("TooManyFunctions")
internal class MaterializedCursor(
    override val columnNames: Array<String>,
    private val rows: List<Array<Any?>>,
) : Cursor {
    override var position: Int = -1
        private set

    override val count: Int get() = rows.size

    override fun moveToFirst(): Boolean = moveToPosition(0)
    override fun moveToNext(): Boolean = moveToPosition(position + 1)

    override fun moveToPosition(position: Int): Boolean {
        this.position = position.coerceIn(-1, rows.size)
        return position in rows.indices
    }

    override fun getColumnIndex(columnName: String): Int {
        val index = columnNames.indexOf(columnName)
        if (index != -1) return index
        // Android also matches "table.column" against "column".
        return columnNames.indexOfFirst { it.substringAfterLast('.') == columnName }
    }

    override fun getColumnIndexOrThrow(columnName: String): Int {
        val index = getColumnIndex(columnName)
        require(index >= 0) { "column '$columnName' does not exist" }
        return index
    }

    private fun value(columnIndex: Int): Any? {
        check(position in rows.indices) { "Cursor is not on a row (position $position of ${rows.size})" }
        return rows[position][columnIndex]
    }

    override fun isNull(columnIndex: Int): Boolean = value(columnIndex) == null

    override fun getString(columnIndex: Int): String? {
        return when (val value = value(columnIndex)) {
            null -> null
            is ByteArray -> value.decodeToString()
            is Double -> value.toString()
            else -> value.toString()
        }
    }

    override fun getLong(columnIndex: Int): Long {
        return when (val value = value(columnIndex)) {
            null -> 0
            is Long -> value
            is Double -> value.toLong()
            is String -> value.trim().toLongOrNull() ?: value.trim().toDoubleOrNull()?.toLong() ?: 0
            else -> 0
        }
    }

    override fun getInt(columnIndex: Int): Int = getLong(columnIndex).toInt()

    override fun getDouble(columnIndex: Int): Double {
        return when (val value = value(columnIndex)) {
            null -> 0.0
            is Long -> value.toDouble()
            is Double -> value
            is String -> value.trim().toDoubleOrNull() ?: 0.0
            else -> 0.0
        }
    }

    override fun getBlob(columnIndex: Int): ByteArray? {
        return when (val value = value(columnIndex)) {
            null -> null
            is ByteArray -> value
            else -> value.toString().encodeToByteArray()
        }
    }

    override fun close() = Unit

    companion object {
        fun read(statement: SQLiteStatement): MaterializedCursor {
            val columnCount = statement.getColumnCount()
            val names = Array(columnCount) { statement.getColumnName(it) }
            val rows = ArrayList<Array<Any?>>()
            while (statement.step()) {
                rows += Array(columnCount) { column ->
                    when (statement.getColumnType(column)) {
                        SQLITE_DATA_NULL -> null
                        SQLITE_DATA_INTEGER -> statement.getLong(column)
                        SQLITE_DATA_FLOAT -> statement.getDouble(column)
                        SQLITE_DATA_BLOB -> statement.getBlob(column)
                        else -> statement.getText(column)
                    }
                }
            }
            return MaterializedCursor(names, rows)
        }
    }
}
