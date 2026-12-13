package com.fsck.k9.mailstore

import app.k9mail.legacy.mailstore.FolderSettings
import assertk.assertThat
import assertk.assertions.isEqualTo
import com.fsck.k9.backend.api.BackendStorage
import com.fsck.k9.crypto.EncryptionExtractor
import com.fsck.k9.mail.internet.MessageExtractor
import com.fsck.k9.message.extractors.AttachmentCounter
import com.fsck.k9.message.extractors.BasicPartInfoExtractor
import com.fsck.k9.message.extractors.MessageFulltextCreator
import com.fsck.k9.message.extractors.MessagePreviewCreator
import com.fsck.k9.storage.messages.FakeLocalMessageUidPrefixProvider
import com.fsck.k9.storage.messages.K9MessageStore
import com.fsck.k9.storage.messages.close
import com.fsck.k9.storage.messages.createDatabase
import com.fsck.k9.storage.messages.createRandomTempDirectory
import java.io.File
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.legacy.sqlite.ConnectionLockableDatabase
import net.thunderbird.legacy.sqlite.ConnectionSQLiteDatabase
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

class K9BackendDefaultStorageTest {
    private val accountId = AccountIdFactory.create()
    private val attachmentDirectory = createRandomTempDirectory()
    private lateinit var sqliteDatabase: ConnectionSQLiteDatabase
    private lateinit var backendStorage: BackendStorage

    @Before
    fun setUp() {
        sqliteDatabase = createDatabase()
        backendStorage = createBackendStorage()
    }

    @After
    fun tearDown() {
        sqliteDatabase.close()
        attachmentDirectory.deleteRecursively()
    }

    @Test
    fun writeAndReadExtraString() {
        backendStorage.setExtraString("testString", "someValue")
        val value = backendStorage.getExtraString("testString")

        assertThat(value).isEqualTo("someValue")
    }

    @Test
    fun updateExtraString() {
        backendStorage.setExtraString("testString", "oldValue")
        backendStorage.setExtraString("testString", "newValue")

        val value = backendStorage.getExtraString("testString")
        assertThat(value).isEqualTo("newValue")
    }

    @Test
    fun writeAndReadExtraInteger() {
        backendStorage.setExtraNumber("testNumber", 42)
        val value = backendStorage.getExtraNumber("testNumber")

        assertThat(value).isEqualTo(42L)
    }

    @Test
    fun updateExtraInteger() {
        backendStorage.setExtraNumber("testNumber", 42)
        backendStorage.setExtraNumber("testNumber", 23)

        val value = backendStorage.getExtraNumber("testNumber")
        assertThat(value).isEqualTo(23L)
    }

    private fun createBackendStorage(): BackendStorage {
        val messageStore = createMessageStore(sqliteDatabase, attachmentDirectory, accountId)
        val folderSettingsProvider = createFolderSettingsProvider()
        return K9BackendStorage(messageStore, folderSettingsProvider, createSaveMessageDataCreator(), emptyList())
    }
}

internal fun createFolderSettingsProvider(): FolderSettingsProvider {
    return mock {
        on { getFolderSettings(any()) } doReturn
            FolderSettings(
                visibleLimit = 25,
                isVisible = true,
                isSyncEnabled = false,
                isNotificationsEnabled = false,
                isPushEnabled = false,
                inTopGroup = false,
            )
    }
}

internal fun createMessageStore(
    sqliteDatabase: ConnectionSQLiteDatabase,
    attachmentDirectory: File,
    accountId: AccountId,
): K9MessageStore {
    val storageFilesProvider = object : StorageFilesProvider {
        override fun getDatabaseFile() = error("Not implemented")
        override fun getAttachmentDirectory() = attachmentDirectory
    }
    return K9MessageStore(
        database = ConnectionLockableDatabase(sqliteDatabase),
        storageFilesProvider = storageFilesProvider,
        basicPartInfoExtractor = BasicPartInfoExtractor(),
        generalSettingsManager = mock(),
        accountId = accountId,
        localMessageUidPrefixProvider = FakeLocalMessageUidPrefixProvider(),
        logger = TestLogger(),
    )
}

internal fun createSaveMessageDataCreator(): SaveMessageDataCreator {
    val logger = TestLogger()
    val messageExtractor = MessageExtractor(logger)
    return SaveMessageDataCreator(
        encryptionExtractor = mock<EncryptionExtractor>(),
        messagePreviewCreator = MessagePreviewCreator.newInstance(messageExtractor, logger),
        messageFulltextCreator = MessageFulltextCreator.newInstance(messageExtractor),
        attachmentCounter = AttachmentCounter.newInstance(messageExtractor),
    )
}
