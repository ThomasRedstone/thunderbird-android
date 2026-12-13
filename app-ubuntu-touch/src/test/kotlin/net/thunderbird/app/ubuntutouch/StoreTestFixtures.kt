package net.thunderbird.app.ubuntutouch

import com.fsck.k9.backend.api.FolderInfo
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mail.MessageDownloadState
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.internet.MimeMessage
import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.feature.account.AccountId

/**
 * Test fixtures that seed mail the way sync does: through the mirrored storage onto Thunderbird's own store (and the
 * older cache it still mirrors into), with each message's connection recorded. Tests that move, flag, file or search
 * messages read the result back from the store, so they must not write the older cache tables directly.
 */
internal class StoreTestFixtures(val database: MailDatabase, directory: File) : AutoCloseable {
    val stores = UtMessageStoreProvider(directory.toPath(), TestLogger())

    init {
        BinaryTempFileBody.setTempDirectory(directory)
    }

    /** The storage sync writes through, bound to [binding] (the connection's [mailCacheBinding] by default). */
    fun storage(account: AccountId, binding: String = currentBinding(account)): MirroredBackendStorage {
        val older = PersistentBackendStorage(database, account.toString(), binding)
        return MirroredBackendStorage(
            stores.backendStorage(account),
            older,
            MirrorOrigins(MessageOriginStore(database), account, binding),
        )
    }

    fun createFolders(account: AccountId, vararg folders: FolderInfo) {
        storage(account).createFolderUpdater().use { it.createFolders(folders.toList()) }
    }

    /** Creates a folder with the validity and connection stamps a completed sync leaves. */
    fun syncedFolder(
        account: AccountId,
        serverId: String,
        type: FolderType = FolderType.REGULAR,
        validity: Long,
        binding: String = currentBinding(account),
    ) {
        createFolders(account, FolderInfo(serverId, serverId, type))
        val folder = storage(account, binding).getFolder(serverId)
        folder.setFolderExtraNumber("imapUidValidity", validity)
        folder.setFolderExtraString(CACHE_BINDING_KEY, binding)
    }

    /** Saves a message, by default as the complete download sync makes. */
    fun saveMessage(
        account: AccountId,
        folder: String,
        uid: String,
        source: String = "Subject: Fixture\r\n\r\nFixture",
        binding: String = currentBinding(account),
        state: MessageDownloadState = MessageDownloadState.FULL,
    ) {
        val message = MimeMessage.parseMimeMessage(
            ByteArrayInputStream(source.toByteArray()),
            false,
            silentEngineLogger,
        ).apply {
            this.uid = uid
        }
        runBlocking { storage(account, binding).getFolder(folder).saveMessage(message, state) }
    }

    fun folder(account: AccountId, serverId: String) = storage(account).getFolder(serverId)

    private fun currentBinding(account: AccountId): String =
        mailCacheBinding(AccountSettingsStorage(database).all().single { it.id == account })

    override fun close() = stores.close()
}

/** One [StoreTestFixtures] per database a test opens, all closed together; [directory] is read when first used. */
internal class StoreFixtureRegistry(private val directory: () -> File) : AutoCloseable {
    private val byDatabase = java.util.IdentityHashMap<MailDatabase, StoreTestFixtures>()

    fun of(database: MailDatabase): StoreTestFixtures =
        byDatabase.getOrPut(database) { StoreTestFixtures(database, directory()) }

    override fun close() {
        byDatabase.values.forEach { it.close() }
        byDatabase.clear()
    }
}
