package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.MessageDownloadState
import kotlinx.coroutines.runBlocking
import net.thunderbird.feature.account.AccountId

internal interface ServerSearchOperations {
    fun search(account: AccountId, folder: String, query: ServerMailQuery, operation: MailOperation): ServerMailResults
    fun open(results: ServerMailResults, uid: String, operation: MailOperation): MailContent
}

/** Explicit network operations only. Results never authorize a cache write without fresh owner/generation checks. */
internal class PersistentServerSearchOperations(
    private val database: MailDatabase,
    private val accounts: UtAccountManager,
    private val sessions: ForegroundMailSessionFactory,
    private val stores: UtMessageStoreProvider? = null,
) : ServerSearchOperations {
    override fun search(
        account: AccountId,
        folder: String,
        query: ServerMailQuery,
        operation: MailOperation,
    ): ServerMailResults = sessions.open(account, operation).use { it.searchServer(folder, query) }

    override fun open(results: ServerMailResults, uid: String, operation: MailOperation): MailContent {
        val owner = checkNotNull(accounts.findById(results.account))
        check(mailCacheBinding(owner) == results.binding) { "Account changed; search again" }
        require(results.messages.any { it.id == uid })
        sessions.open(results.account, operation).use { session ->
            session.openServerResult(results, uid) { message ->
                // One writer at a time: the check of the cached mailbox and the save are not interleaved.
                synchronized(database) {
                    operation.ensureActive()
                    // The store write Thunderbird makes for a complete download, mirrored to the old cache.
                    val cache = sessions.syncStorage(owner.id, results.binding).getFolder(results.folder)
                    val generation = cache.getFolderExtraNumber("imapUidValidity")
                    val binding = cache.getFolderExtraString(CACHE_BINDING_KEY)
                    val untouched = generation == null && binding == null && cache.getMessageServerIds().isEmpty()
                    if (!untouched) {
                        check(generation == results.generation && binding == results.binding) {
                            "Cached mailbox changed; refresh and search again"
                        }
                    }
                    runBlocking { cache.saveMessage(message, MessageDownloadState.FULL) }
                    if (untouched) {
                        cache.setFolderExtraNumber("imapUidValidity", results.generation)
                        cache.setFolderExtraString(CACHE_BINDING_KEY, results.binding)
                    }
                }
            }
        }
        lateinit var content: MailContent
        accounts.withCurrentAccount(owner) {
            operation.ensureActive()
            content =
                PersistentLiveMailRepository(database, sessions, stores = stores).content(owner.id, results.folder, uid)
        }
        return content
    }
}
