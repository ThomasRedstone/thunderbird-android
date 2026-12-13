package net.thunderbird.legacy.sqlite

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import kotlin.test.AfterTest
import kotlin.test.Test

class ConnectionSQLiteDatabaseTest {
    private val database = ConnectionSQLiteDatabase(BundledSQLiteDriver().open(":memory:"))
    private val lockableDatabase = ConnectionLockableDatabase(database)

    init {
        database.execSQL("CREATE TABLE items (id INTEGER PRIMARY KEY, name TEXT UNIQUE, size INTEGER, data BLOB)")
    }

    @AfterTest
    fun tearDown() {
        lockableDatabase.close()
    }

    @Test
    fun `insert returns the row id and query reads typed values back`() {
        val id = database.insert("items", null, values("a", 3, byteArrayOf(1, 2)))

        val columns = arrayOf("id", "name", "size", "data")
        database.query("items", columns, "id = ?", arrayOf(id.toString()), null, null, null)
            .use { cursor ->
                assertThat(cursor.count).isEqualTo(1)
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getLong(0)).isEqualTo(id)
                assertThat(cursor.getStringOrNull("name")).isEqualTo("a")
                assertThat(cursor.getInt(2)).isEqualTo(3)
                assertThat(cursor.getString(2)).isEqualTo("3")
                assertThat(cursor.getBlob(3)!!.toList()).containsExactly(1.toByte(), 2.toByte())
                assertThat(cursor.moveToNext()).isFalse()
            }
    }

    @Test
    fun `insert returns -1 on a constraint violation and insertOrThrow throws`() {
        database.insert("items", null, values("a", 1))

        assertThat(database.insert("items", null, values("a", 2))).isEqualTo(-1L)
        assertFailure { database.insertOrThrow("items", null, values("a", 2)) }
    }

    @Test
    fun `insertWithOnConflict replace overwrites the row`() {
        database.insert("items", null, values("a", 1))
        database.insertWithOnConflict("items", null, values("a", 2), SQLiteDatabase.CONFLICT_REPLACE)

        database.rawQuery("SELECT size FROM items WHERE name = ?", arrayOf("a")).use { cursor ->
            assertThat(cursor.count).isEqualTo(1)
            cursor.moveToFirst()
            assertThat(cursor.getLong(0)).isEqualTo(2L)
        }
    }

    @Test
    fun `update and delete report affected rows`() {
        database.insert("items", null, values("a", 1))
        database.insert("items", null, values("b", 1))

        val updated = database.update("items", ContentValues().apply { putNull("size") }, "size = ?", arrayOf("1"))
        val deleted = database.delete("items", "name = ?", arrayOf("a"))

        assertThat(updated).isEqualTo(2)
        assertThat(deleted).isEqualTo(1)
        database.rawQuery("SELECT size FROM items", null).use { cursor ->
            cursor.moveToFirst()
            assertThat(cursor.getLongOrNull(0)).isNull()
        }
    }

    @Test
    fun `a failing transaction rolls back nested work`() {
        assertFailure {
            lockableDatabase.execute(true) { db ->
                db.insert("items", null, values("a", 1))
                lockableDatabase.execute(true) { inner -> inner.insert("items", null, values("b", 1)) }
                error("fail")
            }
        }

        val count = lockableDatabase.execute(false) { db ->
            db.rawQuery("SELECT COUNT(*) FROM items", null).use { cursor ->
                cursor.moveToFirst()
                cursor.getInt(0)
            }
        }
        assertThat(count).isEqualTo(0)
    }

    @Test
    fun `version reads and writes user_version`() {
        database.version = 92

        assertThat(database.version).isEqualTo(92)
    }

    private fun values(name: String, size: Int, data: ByteArray? = null) = ContentValues().apply {
        put("name", name)
        put("size", size)
        put("data", data)
    }
}
