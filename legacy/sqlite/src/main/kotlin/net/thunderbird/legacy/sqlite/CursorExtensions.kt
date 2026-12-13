package net.thunderbird.legacy.sqlite

// Mirrors androidx.core.database and net.thunderbird.core.android.common.database.

fun Cursor.getStringOrNull(columnIndex: Int): String? = if (isNull(columnIndex)) null else getString(columnIndex)

fun Cursor.getIntOrNull(columnIndex: Int): Int? = if (isNull(columnIndex)) null else getInt(columnIndex)

fun Cursor.getLongOrNull(columnIndex: Int): Long? = if (isNull(columnIndex)) null else getLong(columnIndex)

fun Cursor.getBlobOrNull(columnIndex: Int): ByteArray? = if (isNull(columnIndex)) null else getBlob(columnIndex)

fun <T> Cursor.map(block: (Cursor) -> T): List<T> {
    return List(count) { index ->
        moveToPosition(index)
        block(this)
    }
}

fun Cursor.getStringOrNull(columnName: String): String? {
    val columnIndex = getColumnIndex(columnName)
    return if (columnIndex == -1 || isNull(columnIndex)) null else getString(columnIndex)
}

fun Cursor.getIntOrNull(columnName: String): Int? {
    val columnIndex = getColumnIndex(columnName)
    return if (columnIndex == -1 || isNull(columnIndex)) null else getInt(columnIndex)
}

fun Cursor.getLongOrNull(columnName: String): Long? {
    val columnIndex = getColumnIndex(columnName)
    return if (columnIndex == -1 || isNull(columnIndex)) null else getLong(columnIndex)
}

fun Cursor.getStringOrThrow(columnName: String): String {
    return getStringOrNull(columnName) ?: error("Column $columnName must not be null")
}

fun Cursor.getIntOrThrow(columnName: String): Int {
    return getIntOrNull(columnName) ?: error("Column $columnName must not be null")
}

fun Cursor.getLongOrThrow(columnName: String): Long {
    return getLongOrNull(columnName) ?: error("Column $columnName must not be null")
}
