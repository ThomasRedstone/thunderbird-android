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
    private val stores: UtMessageStoreProvider,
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
                    // The store write Thunderbird makes for a complete download; generation and binding come
                    // from the store.
                    val stored = sessions.syncStorage(owner.id, results.binding).getFolder(results.folder)
                    val generation = stored.getFolderExtraNumber("imapUidValidity")
                    val binding = stored.getFolderExtraString(CACHE_BINDING_KEY)
                    val untouched = generation == null && binding == null && stored.getMessageServerIds().isEmpty()
                    if (!untouched) {
                        check(generation == results.generation && binding == results.binding) {
                            "Cached mailbox changed; refresh and search again"
                        }
                    }
                    val saved = runCatching { runBlocking { stored.saveMessage(message, MessageDownloadState.FULL) } }
                    saved.onFailure {
                        // A message saved without its generation would make every later open of this mailbox fail.
                        if (untouched) runCatching { stored.destroyMessages(listOf(uid)) }
                    }.getOrThrow()
                    if (untouched) {
                        stored.setFolderExtraNumber("imapUidValidity", results.generation)
                        stored.setFolderExtraString(CACHE_BINDING_KEY, results.binding)
                    }
                }
            }
        }
        lateinit var content: MailContent
        accounts.withCurrentAccount(owner) {
            operation.ensureActive()
            content =
                PersistentLiveMailRepository(database, sessions, stores).content(owner.id, results.folder, uid)
        }
        return content
    }
}
