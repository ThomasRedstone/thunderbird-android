package com.fsck.k9.storage.messages

import net.thunderbird.legacy.sqlite.ConnectionLockableDatabase
import net.thunderbird.legacy.sqlite.ConnectionSQLiteDatabase
import assertk.assertThat
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import org.junit.After
import org.junit.Before
import org.junit.Test

class CheckFolderOperationsTest {
    private lateinit var sqliteDatabase: ConnectionSQLiteDatabase
    private lateinit var checkFolderOperations: CheckFolderOperations

    @Before
    fun setUp() {
        sqliteDatabase = createDatabase()
        val lockableDatabase = ConnectionLockableDatabase(sqliteDatabase)
        checkFolderOperations = CheckFolderOperations(lockableDatabase)
    }

    @After
    fun tearDown() {
        sqliteDatabase.close()
    }

    @Test
    fun `hasPushEnabledFolder() with one folder enabled for push`() {
        sqliteDatabase.createFolder(pushEnabled = true)
        sqliteDatabase.createFolder(pushEnabled = false)

        val result = checkFolderOperations.hasPushEnabledFolder()

        assertThat(result).isTrue()
    }

    @Test
    fun `hasPushEnabledFolder() with no folder enabled for push`() {
        sqliteDatabase.createFolder(pushEnabled = false)
        sqliteDatabase.createFolder(pushEnabled = false)

        val result = checkFolderOperations.hasPushEnabledFolder()

        assertThat(result).isFalse()
    }
}
