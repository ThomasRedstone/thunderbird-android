package net.thunderbird.app.ubuntutouch

import com.fsck.k9.crypto.EncryptionExtractor
import com.fsck.k9.crypto.EncryptionResult
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.Message
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mailstore.FolderSettingsProvider
import com.fsck.k9.mailstore.SaveMessageDataCreator
import com.fsck.k9.message.extractors.AttachmentCounter
import com.fsck.k9.message.extractors.MessageFulltextCreator
import com.fsck.k9.message.extractors.MessagePreviewCreator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.core.preference.storage.Storage
import net.thunderbird.core.preference.storage.StorageEditor
import net.thunderbird.core.preference.storage.StorageProvider
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.storage.profile.AvatarDto
import net.thunderbird.feature.account.storage.profile.AvatarTypeDto
import net.thunderbird.feature.account.storage.profile.ProfileDto

/** Visible limit given to every folder the store creates; the sync engine still bounds a run by its own config. */
internal const val UT_FOLDER_VISIBLE_LIMIT = 100

/** The UT app has no OpenPGP or S/MIME handling in the store, so no message is ever reported as encrypted. */
internal object NoEncryptionExtractor : EncryptionExtractor {
    override fun extractEncryption(message: Message): EncryptionResult? = null
}

/** A [StorageProvider] holding no imported per-folder settings; every lookup falls back to the defaults. */
internal object EmptyStorageProvider : StorageProvider {
    override val storage: Storage = object : Storage {
        override fun isEmpty(): Boolean = true
        override fun contains(key: String): Boolean = false
        override fun getAll(): Map<String, String> = emptyMap()
        override fun getBoolean(key: String, defValue: Boolean): Boolean = defValue
        override fun getInt(key: String, defValue: Int): Int = defValue
        override fun getLong(key: String, defValue: Long): Long = defValue
        override fun getString(key: String): String = throw NoSuchElementException(key)
        override fun getStringOrDefault(key: String, defValue: String): String = defValue
        override fun getStringOrNull(key: String): String? = null
    }

    override fun createStorageEditor(): StorageEditor = object : StorageEditor {
        override fun putBoolean(key: String, value: Boolean): StorageEditor = this
        override fun putInt(key: String, value: Int): StorageEditor = this
        override fun putLong(key: String, value: Long): StorageEditor = this
        override fun putString(key: String, value: String?): StorageEditor = this
        override fun remove(key: String): StorageEditor = this
        override fun commit(): Boolean = true
    }
}

/**
 * [FolderSettingsProvider] only reads `displayCount` from the account manager. UT accounts live in
 * [UtAccountManager], so this answers `findById` with a placeholder account carrying the fixed visible limit and
 * rejects everything else.
 */
internal class FolderDefaultsAccountManager(private val account: (AccountId) -> LegacyAccount) : LegacyAccountManager {
    override fun findById(accountId: AccountId): LegacyAccount = account(accountId)
    override fun findAll(): List<LegacyAccount> = unsupported()
    override fun observeAll(): Flow<List<LegacyAccount>> = flowOf(emptyList())
    override fun observeById(accountId: AccountId): Flow<LegacyAccount?> = flowOf(null)
    override fun moveAccount(accountId: AccountId, newPosition: Int): Unit = unsupported()
    override suspend fun create(account: LegacyAccount): Unit = unsupported()
    override fun createSync(account: LegacyAccount): Unit = unsupported()
    override suspend fun update(accountId: AccountId, transform: (LegacyAccount) -> LegacyAccount): LegacyAccount? =
        unsupported()

    override fun updateSync(accountId: AccountId, transform: (LegacyAccount) -> LegacyAccount): LegacyAccount? =
        unsupported()

    private fun unsupported(): Nothing = throw UnsupportedOperationException("UT accounts are not LegacyAccounts")
}

internal fun utFolderSettingsProvider(accountId: AccountId) =
    FolderSettingsProvider(EmptyStorageProvider, FolderDefaultsAccountManager(::folderDefaultsAccount), accountId)

internal fun utSaveMessageDataCreator() = SaveMessageDataCreator(
    encryptionExtractor = NoEncryptionExtractor,
    messagePreviewCreator = MessagePreviewCreator.newInstance(engineMessageExtractor, silentEngineLogger),
    messageFulltextCreator = MessageFulltextCreator.newInstance(engineMessageExtractor),
    attachmentCounter = AttachmentCounter.newInstance(engineMessageExtractor),
)

/** Carries only the identity and the folder visible limit; none of the fields is ever shown or persisted. */
internal fun folderDefaultsAccount(id: AccountId) = LegacyAccount(
    id = id,
    name = null,
    email = "",
    profile = ProfileDto(id, "", 0, AvatarDto(id, AvatarTypeDto.MONOGRAM, null, null, null)),
    incomingServerSettings = ServerSettings("imap", "", 0, ConnectionSecurity.NONE, AuthType.NONE, "", null, null),
    outgoingServerSettings = ServerSettings("smtp", "", 0, ConnectionSecurity.NONE, AuthType.NONE, "", null, null),
    displayCount = UT_FOLDER_VISIBLE_LIMIT,
    identities = emptyList(),
)
