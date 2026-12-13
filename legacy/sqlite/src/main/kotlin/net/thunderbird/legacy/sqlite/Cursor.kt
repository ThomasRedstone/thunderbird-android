package net.thunderbird.legacy.sqlite

/**
 * The subset of `android.database.Cursor` that the legacy message store uses.
 */
@Suppress("TooManyFunctions")
interface Cursor : AutoCloseable {
    val count: Int
    val position: Int
    val columnNames: Array<String>

    fun moveToFirst(): Boolean
    fun moveToNext(): Boolean
    fun moveToPosition(position: Int): Boolean

    fun getColumnIndex(columnName: String): Int
    fun getColumnIndexOrThrow(columnName: String): Int

    fun isNull(columnIndex: Int): Boolean
    fun getString(columnIndex: Int): String?
    fun getInt(columnIndex: Int): Int
    fun getLong(columnIndex: Int): Long
    fun getDouble(columnIndex: Int): Double
    fun getBlob(columnIndex: Int): ByteArray?

    override fun close()
}
