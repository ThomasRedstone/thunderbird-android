package net.thunderbird.app.ubuntutouch

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.fsck.k9.mailstore.K9BackendStorage
import com.fsck.k9.mailstore.StorageFilesProvider
import com.fsck.k9.message.extractors.BasicPartInfoExtractor
import com.fsck.k9.storage.StoreSchema
import com.fsck.k9.storage.messages.K9MessageStore
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.common.appConfig.PlatformConfigProvider
import net.thunderbird.core.preference.GeneralSettings
import net.thunderbird.core.preference.GeneralSettingsManager
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.message.list.LocalMessageUidPrefixProvider
import net.thunderbird.legacy.sqlite.ConnectionLockableDatabase
import net.thunderbird.legacy.sqlite.ConnectionSQLiteDatabase

private const val STORE_DIRECTORY = "thunderbird-store"
private const val ATTACHMENT_DIRECTORY_SUFFIX = "-attachments"

/** An existing store database whose schema version is not the one this build creates; it is never migrated. */
internal class MessageStoreVersionException(val found: Int, val expected: Int) :
    IllegalStateException("Message store schema version $found is not supported (expected $expected)")

/**
 * Opens Thunderbird's own [K9MessageStore] for each account, on a bundled-SQLite file under
 * `<dataDirectory>/thunderbird-store/<accountId>.db`.
 *
 * A missing file gets the current schema from [StoreSchema]; an existing one must already be at
 * [StoreSchema.DB_VERSION] or opening fails with [MessageStoreVersionException]. Stores are cached per account
 * until [close].
 *
 * The store is returned without `ListenableMessageStore` (needs a main dispatcher) and `NotifierMessageStore`
 * (tied to Android's `LocalStore`); nothing observes changes yet.
 */
internal class UtMessageStoreProvider(
    dataDirectory: Path,
    private val logger: Logger,
    private val generalSettingsManager: GeneralSettingsManager = UtGeneralSettingsManager(),
    private val localMessageUidPrefixProvider: LocalMessageUidPrefixProvider = UtLocalMessageUidPrefixProvider(),
) : AutoCloseable {
    private val root: Path = dataDirectory.resolve(STORE_DIRECTORY)
    private val open = ConcurrentHashMap<AccountId, OpenStore>()

    private class OpenStore(val store: K9MessageStore, val database: ConnectionLockableDatabase)

    fun get(accountId: AccountId): K9MessageStore = synchronized(this) {
        open[accountId]?.store ?: openStore(accountId).also { open[accountId] = it }.store
    }

    /** Thunderbird's own backend storage over the account's store, as the sync engine writes through it. */
    fun backendStorage(accountId: AccountId): K9BackendStorage = K9BackendStorage(
        messageStore = get(accountId),
        folderSettingsProvider = utFolderSettingsProvider(accountId),
        saveMessageDataCreator = utSaveMessageDataCreator(),
        listeners = emptyList(),
    )

    /** Closes the account's connection; a later [get] reopens it. */
    fun close(accountId: AccountId) = synchronized(this) {
        open.remove(accountId)?.database?.close()
        Unit
    }

    override fun close() = synchronized(this) {
        open.values.forEach { it.database.close() }
        open.clear()
    }

    private fun openStore(accountId: AccountId): OpenStore {
        createPrivateDirectory(root)
        val databaseFile = root.resolve("$accountId.db")
        val attachmentDirectory = root.resolve("$accountId$ATTACHMENT_DIRECTORY_SUFFIX")
        createPrivateDirectory(attachmentDirectory)

        val fresh = !Files.exists(databaseFile)
        val connection = BundledSQLiteDriver().open(databaseFile.toString())
        val sqlite = ConnectionSQLiteDatabase(connection)
        try {
            if (fresh) {
                createSchema(sqlite)
            } else {
                val found = sqlite.version
                if (found != StoreSchema.DB_VERSION) throw MessageStoreVersionException(found, StoreSchema.DB_VERSION)
            }
        } catch (@Suppress("TooGenericExceptionCaught") e: Throwable) {
            connection.close()
            if (fresh) Files.deleteIfExists(databaseFile)
            throw e
        }

        val database = ConnectionLockableDatabase(sqlite)
        val files = object : StorageFilesProvider {
            override fun getDatabaseFile(): File = databaseFile.toFile()
            override fun getAttachmentDirectory(): File = attachmentDirectory.toFile()
        }
        val store = K9MessageStore(
            database = database,
            storageFilesProvider = files,
            basicPartInfoExtractor = BasicPartInfoExtractor(),
            generalSettingsManager = generalSettingsManager,
            accountId = accountId,
            localMessageUidPrefixProvider = localMessageUidPrefixProvider,
            logger = logger,
        )
        return OpenStore(store, database)
    }

    /** Schema and version go in one transaction, so a crash never leaves a half-created file looking current. */
    private fun createSchema(sqlite: ConnectionSQLiteDatabase) {
        sqlite.execSQL("BEGIN EXCLUSIVE TRANSACTION")
        try {
            StoreSchema.createFromScratch(sqlite)
            sqlite.version = StoreSchema.DB_VERSION
            sqlite.execSQL("COMMIT TRANSACTION")
        } catch (@Suppress("TooGenericExceptionCaught") e: Throwable) {
            runCatching { sqlite.execSQL("ROLLBACK TRANSACTION") }
            throw e
        }
    }

    private fun createPrivateDirectory(directory: Path) {
        val permissions = PosixFilePermissions.fromString("rwx------")
        Files.createDirectories(directory, PosixFilePermissions.asFileAttribute(permissions))
        Files.setPosixFilePermissions(directory, permissions)
    }
}

/** Same prefix as Thunderbird's internal `DefaultLocalMessageUidPrefixProvider`, which is not visible to apps. */
internal class UtLocalMessageUidPrefixProvider : LocalMessageUidPrefixProvider {
    override fun get(): String = "K9LOCAL:"
}

/** In-memory general settings with debug logging off, so store code never logs file names. */
internal class UtGeneralSettingsManager : GeneralSettingsManager {
    private val settings = MutableStateFlow(
        GeneralSettings(
            platformConfigProvider = object : PlatformConfigProvider {
                override val isDebug: Boolean = false
            },
        ),
    )

    override fun save(config: GeneralSettings) {
        settings.value = config
    }

    override fun getConfig(): GeneralSettings = settings.value

    override fun getConfigFlow(): Flow<GeneralSettings> = settings

    @Deprecated("Use getConfig()", ReplaceWith("getConfig()"))
    override fun getSettings(): GeneralSettings = settings.value

    @Deprecated("Use getConfigFlow()", ReplaceWith("getConfigFlow()"))
    override fun getSettingsFlow(): Flow<GeneralSettings> = settings
}
