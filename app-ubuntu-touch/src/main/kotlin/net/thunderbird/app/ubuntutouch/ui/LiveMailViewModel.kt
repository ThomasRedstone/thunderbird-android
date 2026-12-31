package net.thunderbird.app.ubuntutouch.ui

import com.fsck.k9.helper.HttpsUnsubscribeUri
import com.fsck.k9.helper.MailtoUnsubscribeUri
import com.fsck.k9.mail.AuthenticationFailedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.thunderbird.app.ubuntutouch.CachedMailHit
import net.thunderbird.app.ubuntutouch.CachedSearchScope
import net.thunderbird.app.ubuntutouch.FormattedViewSession
import net.thunderbird.app.ubuntutouch.LinkOpener
import net.thunderbird.app.ubuntutouch.LiveMailRepository
import net.thunderbird.app.ubuntutouch.MAX_SEARCH_LENGTH
import net.thunderbird.app.ubuntutouch.MailContent
import net.thunderbird.app.ubuntutouch.MailFolder
import net.thunderbird.app.ubuntutouch.MailMessageKey
import net.thunderbird.app.ubuntutouch.MailOperation
import net.thunderbird.app.ubuntutouch.MailSelection
import net.thunderbird.app.ubuntutouch.MailSelectionAction
import net.thunderbird.app.ubuntutouch.MailSort
import net.thunderbird.app.ubuntutouch.MailSortContext
import net.thunderbird.app.ubuntutouch.MailSortPreferences
import net.thunderbird.app.ubuntutouch.MailSourcePage
import net.thunderbird.app.ubuntutouch.MailSummary
import net.thunderbird.app.ubuntutouch.MessageHtmlViewer
import net.thunderbird.app.ubuntutouch.NewMailNotifier
import net.thunderbird.app.ubuntutouch.RefileKind
import net.thunderbird.app.ubuntutouch.ResponseMode
import net.thunderbird.app.ubuntutouch.UnavailableMessageHtmlViewer
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.app.ubuntutouch.UtMailAccount
import net.thunderbird.app.ubuntutouch.canDiscardAccountChanges
import net.thunderbird.app.ubuntutouch.canRefileOpen
import net.thunderbird.app.ubuntutouch.emptyKind
import net.thunderbird.app.ubuntutouch.folderActionNotice
import net.thunderbird.app.ubuntutouch.forMailEvent
import net.thunderbird.app.ubuntutouch.foregroundMailNotice
import net.thunderbird.app.ubuntutouch.handleLocalMailAction
import net.thunderbird.app.ubuntutouch.isLocalMailWrite
import net.thunderbird.app.ubuntutouch.isMessageList
import net.thunderbird.app.ubuntutouch.isRefile
import net.thunderbird.app.ubuntutouch.readSource
import net.thunderbird.app.ubuntutouch.refileTarget
import net.thunderbird.app.ubuntutouch.retainListedSelection
import net.thunderbird.app.ubuntutouch.searchAccount
import net.thunderbird.app.ubuntutouch.searchAccounts
import net.thunderbird.app.ubuntutouch.sortContext
import net.thunderbird.app.ubuntutouch.sortedForDisplay
import net.thunderbird.app.ubuntutouch.spansAccounts
import net.thunderbird.app.ubuntutouch.syncQueuedFlags
import net.thunderbird.app.ubuntutouch.toSeed
import net.thunderbird.app.ubuntutouch.unifiedInboxAvailable
import net.thunderbird.app.ubuntutouch.unifiedInboxSearch
import net.thunderbird.app.ubuntutouch.unifiedMessages
import net.thunderbird.app.ubuntutouch.withFlagSyncResult
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.core.preference.interaction.PostRemoveNavigation
import net.thunderbird.core.ui.contract.mvi.BaseViewModel
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderRole
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderRemoteContentChoice

internal data class ComposeRequest(val account: AccountId, val id: String, val notice: String? = null)

internal data class LiveMailState(
    val accounts: List<UtMailAccount>,
    val account: AccountId? = null,
    val folders: List<MailFolder> = emptyList(),
    /** Folders of the open account that cannot take a moved message yet (never synced); a move never offers them. */
    val moveBlocked: Set<String> = emptySet(),
    val folder: MailFolder? = null,
    val messages: List<MailSummary> = emptyList(),
    val content: MailContent? = null,
    val source: MailSourcePage? = null,
    val query: String = "",
    val searchScope: CachedSearchScope = CachedSearchScope.FOLDER,
    val searchHits: List<CachedMailHit> = emptyList(),
    /**
     * Only the Unified Inbox's own messages are searched. Typing in the Unified Inbox searches every account, as
     * Thunderbird's "Search everywhere" does, until this is chosen.
     */
    val unifiedInboxOnly: Boolean = false,
    val returnFolder: MailFolder? = null,
    val returnAccount: AccountId? = null,
    val composeRequest: ComposeRequest? = null,
    val pendingActions: Int = 0,
    val confirmDiscard: Boolean = false,
    val busy: Boolean = false,
    val canCancel: Boolean = false,
    val cancelling: Boolean = false,
    val notice: String? = null,
    val sort: MailSort = MailSort.NEWEST,
    val selection: MailSelection = MailSelection(),
    /** The open account's Archive and Trash folders, when it has them; bulk archive and delete file there. */
    val archiveFolder: String? = null,
    val trashFolder: String? = null,
    /** The open account's Drafts folder when its messages open in the composer; null when they open in the reader. */
    val draftsFolder: String? = null,
    /** The open account's Spam folder, when it has one; reporting spam files there. */
    val spamFolder: String? = null,
    /** The thread root whose messages the list shows instead of the folder's conversations; null shows the folder. */
    val thread: Long? = null,
    /** The password account whose server rejected its password on the last sync; Thunderbird's edit screen fixes it. */
    val passwordRejected: AccountId? = null,
    /** The open account can search its server (Thunderbird's "Search on server"). */
    val serverSearch: Boolean = false,
    /** The last server search failed; the screen says so with Thunderbird's own string. */
    val serverSearchFailed: Boolean = false,
    /** The open folder has more messages on the server than its visible limit: the list ends in "Load more". */
    val moreMessages: Boolean = false,
) {
    val searchAllFolders: Boolean get() = searchScope != CachedSearchScope.FOLDER

    /** The Unified Inbox's search runs over every account's folders rather than over the Inboxes it lists. */
    val searchesEverywhere: Boolean
        get() = (searchScope == CachedSearchScope.ALL_ACCOUNTS) ||
            (searchScope == CachedSearchScope.UNIFIED_INBOX && query.isNotBlank() && !unifiedInboxOnly)
    override fun toString(): String = "LiveMailState(redacted)"
}

internal sealed interface LiveMailEvent {
    data class Selection(val action: MailSelectionAction) : LiveMailEvent
    data class Sort(val sort: MailSort) : LiveMailEvent

    /**
     * Opens the account's Inbox, as Thunderbird opens an account's default folder; there is no folder page.
     * [startup] is the one-off open at app start: it always syncs the folder list and Inbox.
     * [folder] opens that folder of the account instead, as a drawer pick from another account does.
     */
    data class OpenAccount(val id: AccountId, val startup: Boolean = false, val folder: MailFolder? = null) :
        LiveMailEvent
    data class OpenFolder(val folder: MailFolder) : LiveMailEvent

    /** Lists the messages of one conversation of the open folder; [Back] returns to the folder. */
    data class OpenThread(val root: Long) : LiveMailEvent

    /** Lists every account's Inbox together; needs two accounts, as Thunderbird's unified inbox does. */
    data object OpenUnifiedInbox : LiveMailEvent
    data class Search(val query: String) : LiveMailEvent {
        override fun toString(): String = "Search(redacted)"
    }

    /** Thunderbird's "Search on server" for the open query, read-only: it stores the matches and lists them. */
    data object SearchOnServer : LiveMailEvent

    /** Thunderbird's "Load more messages" footer of the open folder. */
    data object LoadMore : LiveMailEvent
    data class SearchScope(val scope: CachedSearchScope) : LiveMailEvent
    data class OpenSearchResult(val hit: CachedMailHit) : LiveMailEvent
    data class OpenMessage(val uid: String) : LiveMailEvent
    data class Source(val offset: Long = 0) : LiveMailEvent

    /** Opens the formatted body; [remoteImages] is the reader's answer to the show-pictures prompt. */
    data class ShowFormatted(val remoteImages: ReaderRemoteContentChoice = ReaderRemoteContentChoice.Undecided) :
        LiveMailEvent
    data class Respond(val mode: ResponseMode) : LiveMailEvent

    /**
     * Thunderbird's unsubscribe action for the open message: a mailto link opens a draft the reader sends, an https
     * link opens in the browser. Nothing is sent or fetched here.
     */
    data object Unsubscribe : LiveMailEvent

    /** [returnToList] closes the open message once the change is stored, as Thunderbird does after mark unread. */
    data class ChangeFlag(val flag: Flag, val enabled: Boolean, val returnToList: Boolean = false) : LiveMailEvent

    /**
     * Files the open message: Trash for delete, Archive, or the picked [target] folder for move. It runs the same
     * single-message move journal as the list's bulk filing, then returns to the folder the message was opened from.
     */
    data class RefileOpen(val kind: RefileKind, val target: String? = null) : LiveMailEvent
    data object DiscardPending : LiveMailEvent
    data object ConfirmDiscard : LiveMailEvent
    data object CancelDiscard : LiveMailEvent

    /** Thunderbird's mark all read for the open folder; queued in the flag journal like any read change. */
    data object MarkAllRead : LiveMailEvent

    /** Empty Trash or Empty Spam: deletes every message of the open folder (only those two offer it). */
    data object EmptyFolder : LiveMailEvent
    data object SyncQueuedFlags : LiveMailEvent
    data object ReloadCached : LiveMailEvent
    data object Refresh : LiveMailEvent
    data object Download : LiveMailEvent
    data object Cancel : LiveMailEvent
    data object Back : LiveMailEvent
}

@Suppress("TooManyFunctions") // One owner for the mail screen's events and the operations they start.
internal class LiveMailViewModel(
    private val manager: UtAccountManager,
    private val repository: LiveMailRepository,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    private val sortPreferences: MailSortPreferences? = null,
    private val htmlViewer: MessageHtmlViewer = UnavailableMessageHtmlViewer,
    private val notifications: NewMailNotifier = NewMailNotifier.None,
    private val linkOpener: LinkOpener = LinkOpener { throw java.io.IOException("No browser in this build") },
    /** Thunderbird's post-remove navigation, read when the open message is filed. */
    private val postRemoveNavigation: () -> PostRemoveNavigation = { PostRemoveNavigation.ReturnToMessageList },
    /** Accounts an automatic mail check has just finished for; see [UtInboxChecks.automaticallyChecked]. */
    mailChecked: Flow<AccountId> = emptyFlow(),
    /** Accounts whose automatic checks have just stopped; see [UtInboxChecks.automaticRefusals]. */
    mailRefused: Flow<AccountId> = emptyFlow(),
) : BaseViewModel<LiveMailState, LiveMailEvent, Nothing>(initialState = LiveMailState(emptyList())),
    AutoCloseable {
    private val selectedSort = sortPreferences?.read() ?: MailSort.NEWEST
    private val scopedSorts = java.util.concurrent.ConcurrentHashMap<MailSortContext, MailSort>()
    private var uiState: LiveMailState
        get() = state.value
        set(value) = updateState { value }

    init {
        uiState = LiveMailState(manager.findAll(), sort = selectedSort)
    }

    private var activeOperation: MailOperation? = null
    private var localWrite: Job? = null
    private var localWriteFailed = false
    private val formattedViewNotice: (MailContent, String) -> Unit = { content, notice ->
        if (state.value.content?.summary?.id == content.summary.id) {
            uiState = state.value.copy(notice = notice)
        }
    }
    private var checkedReload: Job? = null

    private val formattedView = FormattedViewSession(htmlViewer, scope, state)

    init {
        scope.launch { mailChecked.collect(::showCheckedMail) }
        scope.launch { mailRefused.offerPasswordUpdates(state, manager) { uiState = it } }
    }

    override fun event(event: LiveMailEvent) {
        val current = state.value.forMailEvent(event)
        if (event == LiveMailEvent.Cancel) {
            cancel(current)
            return
        }
        if (current.busy ||
            handleLocalMailAction(event, current, { uiState = it }, { load(current, action = event) }) ||
            handleActions(event, current)
        ) {
            return
        }
        when (event) {
            is LiveMailEvent.Sort -> sort(current, event)

            is LiveMailEvent.OpenAccount -> openAccount(event)

            LiveMailEvent.OpenUnifiedInbox -> openUnifiedInbox()

            is LiveMailEvent.OpenFolder -> {
                require(event.folder in current.folders)
                load(
                    current.copy(
                        folder = event.folder,
                        messages = emptyList(),
                        content = null,
                        query = "",
                        searchScope = CachedSearchScope.FOLDER,
                        searchHits = emptyList(),
                        returnFolder = null,
                        returnAccount = null,
                        thread = null,
                    ),
                    network = repository.neverChecked(checkNotNull(current.account), event.folder.id),
                )
            }

            is LiveMailEvent.OpenMessage -> {
                require(!current.searchAllFolders && current.messages.any { it.id == event.uid })
                openMessage(current, event.uid)
            }

            LiveMailEvent.Refresh -> load(current, network = true)

            LiveMailEvent.Download -> load(current, uid = current.content?.summary?.id, download = true)

            LiveMailEvent.Back -> back(current)

            else -> Unit
        }
    }

    /** Like Thunderbird, a message of the Drafts folder opens in the composer (EDIT_DRAFT), others in the reader. */
    private fun openMessage(current: LiveMailState, uid: String) {
        if (current.draftsFolder != null && current.folder?.id == current.draftsFolder) {
            load(current, uid = uid, download = true, action = LiveMailEvent.Respond(ResponseMode.EDIT_DRAFT))
        } else {
            load(current, uid = uid)
        }
    }

    private fun openUnifiedInbox() {
        val accounts = manager.findAll()
        require(unifiedInboxAvailable(accounts.size))
        // The first account carries the list: its id keeps the screen's account-bound parts valid, and the
        // synthetic folder is never read. Rows come from every account's Inbox, each with its own account.
        load(
            LiveMailState(
                accounts,
                account = accounts.first().id,
                folder = UNIFIED_CARRIER_FOLDER,
                searchScope = CachedSearchScope.UNIFIED_INBOX,
                sort = selectedSort,
            ),
            network = accounts.any { repository.folderWithRole(it.id, FolderRole.INBOX) == null },
        )
    }

    /**
     * Opens the account on [LiveMailEvent.OpenAccount.folder], or else its default folder (the Inbox). An account
     * whose folder list was never fetched has no Inbox cached yet: it syncs the folder list and Inbox on open, and
     * the Inbox is picked once the folders are known. An Inbox that was never checked syncs on open, as
     * [LiveMailEvent.OpenFolder] does; a folder of another account picked in the drawer opens from the cache.
     */
    private fun openAccount(event: LiveMailEvent.OpenAccount) {
        require(manager.findById(event.id) != null)
        val folder = event.folder ?: repository.defaultFolder(event.id, repository.folders(event.id))
        load(
            LiveMailState(manager.findAll(), account = event.id, folder = folder, sort = selectedSort),
            network = event.startup || folder == null ||
                (event.folder == null && repository.neverChecked(event.id, folder.id)),
            action = event.takeIf { it.startup || folder == null },
        )
    }

    /**
     * Thunderbird's back (`MessageHomeActivity.handleOnBackPressed`): a message or thread returns to its list. From a
     * list, with the unified inbox shown (two accounts or more) back opens it; otherwise a folder other than the
     * account's default one opens the default (the Inbox). On the unified inbox, or the default folder, Thunderbird
     * leaves the app; an Ubuntu Touch app is closed from the shell, so back does nothing there.
     */
    private fun back(current: LiveMailState) {
        val restored = current.copy(
            content = null,
            account = current.returnAccount ?: current.account,
            folder = current.returnFolder ?: current.folder,
            returnFolder = null,
            returnAccount = null,
            notice = null,
        )
        when {
            current.content == null && current.thread != null -> uiState = current.copy(thread = null, notice = null)

            current.content != null && restored.account != current.account -> load(restored)

            current.content != null -> uiState = restored

            current.searchScope == CachedSearchScope.UNIFIED_INBOX -> Unit

            unifiedInboxAvailable(current.accounts.size) -> openUnifiedInbox()

            else -> current.listBackTarget(repository)?.let { folder ->
                load(
                    current.openedOn(folder),
                    network = repository.neverChecked(checkNotNull(current.account), folder.id),
                )
            }
        }
    }

    private fun cancel(current: LiveMailState) {
        if (current.busy && current.canCancel) {
            activeOperation?.cancelIn(scope)
            uiState =
                current.copy(cancelling = true, notice = "Cancelling… Waiting for the operation to stop.")
        }
    }

    private fun sort(current: LiveMailState, event: LiveMailEvent.Sort) {
        if (current.isMessageList()) {
            scopedSorts[checkNotNull(current.sortContext())] = event.sort
            load(current.copy(sort = event.sort), action = event)
        }
    }

    private fun changeSearchScope(current: LiveMailState, event: LiveMailEvent.SearchScope) {
        val unified = current.searchScope == CachedSearchScope.UNIFIED_INBOX
        if (current.folder == null || current.content != null) return
        if (!unified) {
            load(current.copy(searchScope = event.scope, messages = emptyList(), searchHits = emptyList()))
        } else if (event.scope == CachedSearchScope.ALL_ACCOUNTS || event.scope == CachedSearchScope.UNIFIED_INBOX) {
            // The Unified Inbox keeps its own list; only what a typed search covers changes.
            load(
                current.copy(
                    unifiedInboxOnly = event.scope == CachedSearchScope.UNIFIED_INBOX,
                    searchHits = emptyList(),
                ),
            )
        }
    }

    @Suppress("CyclomaticComplexMethod") // Routes each event of the open message to its operation.
    private fun handleActions(event: LiveMailEvent, current: LiveMailState): Boolean {
        when (event) {
            LiveMailEvent.ReloadCached -> load(current.forCachedReload(), action = event)

            is LiveMailEvent.Search, LiveMailEvent.SearchOnServer, LiveMailEvent.LoadMore -> searchEvent(current, event)

            is LiveMailEvent.SearchScope -> changeSearchScope(current, event)

            is LiveMailEvent.OpenSearchResult -> openSearchResult(current, event.hit)

            is LiveMailEvent.Respond,
            is LiveMailEvent.ChangeFlag,
            -> current.content?.let { load(current, uid = it.summary.id, action = event) }

            LiveMailEvent.Unsubscribe -> unsubscribe(current)

            is LiveMailEvent.RefileOpen ->
                if (current.canRefileOpen(event)) {
                    load(current, uid = current.neighbourAfterRemove(postRemoveNavigation()), action = event)
                }

            is LiveMailEvent.ShowFormatted -> formattedView.show(current, event.remoteImages, formattedViewNotice)

            LiveMailEvent.DiscardPending -> uiState = current.copy(confirmDiscard = true)

            LiveMailEvent.CancelDiscard -> uiState = current.copy(confirmDiscard = false)

            LiveMailEvent.ConfirmDiscard -> if (current.canDiscardAccountChanges()) {
                load(current.copy(confirmDiscard = false), uid = current.content?.summary?.id, action = event)
            }

            else -> return false
        }
        return true
    }

    private fun unsubscribe(current: LiveMailState) {
        val target = current.content?.unsubscribe ?: return
        val account = current.account ?: return
        when (target) {
            // The link's own draft opens in the composer; the reader taps Send, so nothing leaves unseen.
            is MailtoUnsubscribeUri -> scope.launch {
                val id = try {
                    withContext(Dispatchers.IO) { repository.composeDraft(account, target.toSeed()) }
                } catch (_: IllegalArgumentException) {
                    null
                }
                uiState = if (id != null) {
                    state.value.copy(composeRequest = ComposeRequest(account, id, null))
                } else {
                    state.value.copy(notice = UNSUBSCRIBE_UNAVAILABLE)
                }
            }

            // The browser asks the reader; the app itself never requests the link.
            is HttpsUnsubscribeUri -> scope.launch {
                val opened = withContext(Dispatchers.IO) {
                    try {
                        linkOpener.open(target.uri)
                        true
                    } catch (_: java.io.IOException) {
                        false
                    }
                }
                if (!opened) uiState = state.value.copy(notice = UNSUBSCRIBE_UNAVAILABLE)
            }
        }
    }

    private fun searchEvent(current: LiveMailState, event: LiveMailEvent) {
        if (event is LiveMailEvent.Search) {
            search(current, event.query)
        } else if (if (event == LiveMailEvent.LoadMore) current.canLoadMore() else current.canSearchOnServer()) {
            load(current, action = event)
        }
    }

    private fun search(current: LiveMailState, query: String) {
        if (current.folder == null || current.content != null) return
        if (query.length > MAX_SEARCH_LENGTH) {
            uiState = current.copy(notice = "Search must be at most $MAX_SEARCH_LENGTH characters.")
        } else {
            load(current.copy(query = query, messages = emptyList(), searchHits = emptyList()))
        }
    }

    private fun openSearchResult(current: LiveMailState, hit: CachedMailHit) {
        require(current.searchAllFolders && current.content == null)
        require(hit in current.searchHits && manager.findById(hit.account) != null)
        require(current.searchScope.spansAccounts || hit.account == current.account)
        load(
            current.copy(
                account = hit.account,
                folder = hit.folder,
                returnAccount = current.account,
                returnFolder = current.folder,
            ),
            uid = hit.message.id,
        )
    }

    private fun usesTransport(network: Boolean, download: Boolean, action: LiveMailEvent?) =
        network || download || action == LiveMailEvent.SearchOnServer || action == LiveMailEvent.SyncQueuedFlags ||
            action == LiveMailEvent.LoadMore ||
            action.isRefile() ||
            action == LiveMailEvent.EmptyFolder

    /** Shows the result of [action]; a change that asks to return to the list also closes the open message. */
    private fun settle(loaded: LiveMailState, operation: MailOperation?, action: LiveMailEvent?) {
        uiState = loaded.copy(
            canCancel = false,
            cancelling = false,
            notice = foregroundMailNotice(operation, loaded, action),
        )
        if (action is LiveMailEvent.ChangeFlag && action.returnToList && loaded.content != null) back(uiState)
    }

    private fun load(
        initial: LiveMailState,
        uid: String? = null,
        network: Boolean = false,
        download: Boolean = false,
        action: LiveMailEvent? = null,
    ) {
        if (initial.account == null) return
        val searching = initial.searchingFor(action)
        val transport = usesTransport(network, download, action)
        val operation = if (transport || searching) MailOperation() else null
        activeOperation = operation
        uiState = initial.copy(
            busy = true,
            canCancel = operation != null,
            cancelling = false,
            notice = null,
            serverSearchFailed = false,
            passwordRejected = null,
        )
        if (action.isLocalMailWrite()) localWriteFailed = false
        val work = scope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    if (action is LiveMailEvent.Source) {
                        repository.readSource(initial, action)
                    } else {
                        perform(initial, uid, network, download, action, operation)
                    }
                }
                settle(loaded, operation, action)
            } catch (exception: CancellationException) {
                throw exception
            } catch (@Suppress("TooGenericExceptionCaught") exception: Exception) {
                if (action.isLocalMailWrite()) localWriteFailed = true
                val rejected = (exception as? PasswordRejectedException)?.account
                val retained =
                    withContext(Dispatchers.IO) {
                        if (keepInitialOnFailure(action, operation)) {
                            initial
                        } else {
                            runCatching { readCache(initial, uid) }.getOrDefault(initial)
                        }
                    }
                uiState = retained.copy(
                    busy = false,
                    canCancel = false,
                    cancelling = false,
                    notice = if (operation?.cancellationRequested == true) {
                        "Cancelled. Cached mail is retained."
                    } else if (rejected != null) {
                        PASSWORD_REJECTED_NOTICE
                    } else {
                        failureNotice(action)
                    },
                    serverSearchFailed = serverSearchFailed(action, operation, rejected),
                    passwordRejected = rejected.takeIf { operation?.cancellationRequested != true },
                )
            } finally {
                if (activeOperation === operation) activeOperation = null
            }
        }
        if (action.isLocalMailWrite()) localWrite = work
    }

    /** Like Thunderbird, showing an Inbox (or the unified one) dismisses that account's new-mail notification. */
    @Suppress("TooGenericExceptionCaught")
    private fun clearOpenedInboxNotifications(shown: LiveMailState) {
        try {
            val accounts = when {
                shown.searchScope == CachedSearchScope.UNIFIED_INBOX -> shown.accounts.map { it.id }

                else -> {
                    val account = shown.account ?: return
                    val inbox = repository.folderWithRole(account, FolderRole.INBOX)
                    if (inbox != null && shown.folder?.id == inbox.id) listOf(account) else return
                }
            }
            accounts.forEach(notifications::clear)
        } catch (_: Exception) {
            // Dismissing a notification must never fail showing the mailbox.
        }
    }

    /** Queues the flag change [action] asks for, on the open message or on the selection. */
    private fun writeFlags(initial: LiveMailState, uid: String?, action: LiveMailEvent?) {
        if (action is LiveMailEvent.ChangeFlag && uid != null) {
            repository.changeFlag(
                checkNotNull(initial.account),
                checkNotNull(initial.folder).id,
                uid,
                action.flag,
                action.enabled,
            )
        }
        if (action is LiveMailEvent.Selection && action.action is MailSelectionAction.ApplyFlag) {
            repository.changeFlags(initial.selection.keys.toList(), action.action.flag, action.action.enabled)
        }
    }

    /** Mark all read and Empty Trash or Spam on the open folder; the notice says what was done. */
    private fun performFolderAction(
        initial: LiveMailState,
        action: LiveMailEvent?,
        operation: MailOperation?,
    ): String? {
        val account = checkNotNull(initial.account)
        val folder = initial.folder?.id
        return when (action) {
            LiveMailEvent.MarkAllRead ->
                folderActionNotice(action, repository.markAllRead(account, checkNotNull(folder)), null)

            LiveMailEvent.EmptyFolder -> {
                val kind = checkNotNull(initial.emptyKind())
                repository.emptyFolder(account, checkNotNull(folder), checkNotNull(operation))
                folderActionNotice(action, 0, kind)
            }

            else -> null
        }
    }

    private fun perform(
        initial: LiveMailState,
        uid: String?,
        network: Boolean,
        download: Boolean,
        action: LiveMailEvent?,
        operation: MailOperation?,
    ): LiveMailState {
        val account = checkNotNull(initial.account)
        operation?.ensureActive()
        val replay = action.syncQueuedFlags(repository, initial, operation)
        writeFlags(initial, uid, action)
        val refileNotice = refileNotice(initial, action, operation)
        val folderNotice = performFolderAction(initial, action, operation)
        if (action is LiveMailEvent.Sort) sortPreferences?.save(action.sort, initial.sortContext())
        if (action == LiveMailEvent.ConfirmDiscard) repository.discardFlags(account)
        if (network) refreshFromServer(account, initial, action, checkNotNull(operation))
        performFolderServerAction(account, initial, action, operation)
        val wholeDraft = action == LiveMailEvent.Respond(ResponseMode.EDIT_DRAFT) && uid != null &&
            repository.isDownloaded(account, checkNotNull(initial.folder).id, checkNotNull(uid))
        if (download && uid != null && !wholeDraft) {
            repository.download(account, checkNotNull(initial.folder).id, uid, checkNotNull(operation))
        }
        operation?.ensureActive()
        val prepared = if (action is LiveMailEvent.Respond && uid != null) {
            val id = repository.respond(account, checkNotNull(initial.folder).id, uid, action.mode)
            // Forwards carry the original's downloaded attachments (ResponseDraftFactory), so no warning is shown.
            initial.copy(composeRequest = ComposeRequest(account, id, null))
        } else {
            initial.afterOpenRefile(action)
        }
        val loaded = readCache(prepared, uid, operation).withFlagSyncResult(replay)
        val shown = if (action is LiveMailEvent.Selection || action is LiveMailEvent.RefileOpen) {
            loaded.copy(selection = MailSelection(), notice = refileNotice)
        } else if (folderNotice != null) {
            loaded.copy(notice = folderNotice)
        } else {
            loaded
        }
        clearOpenedInboxNotifications(shown)
        return shown
    }

    /** Files the selection, or the open message, as [action] asks; the notice says what was filed, or null. */
    private fun refileNotice(initial: LiveMailState, action: LiveMailEvent?, operation: MailOperation?): String? {
        val (keys, filing) = when (action) {
            is LiveMailEvent.Selection ->
                initial.selection.keys.toList() to action.action as? MailSelectionAction.Refile

            is LiveMailEvent.RefileOpen -> {
                val opened = checkNotNull(initial.content)
                val key =
                    MailMessageKey(checkNotNull(initial.account), checkNotNull(initial.folder).id, opened.summary.id)
                listOf(key) to MailSelectionAction.Refile(action.kind, action.target)
            }

            else -> emptyList<MailMessageKey>() to null
        }
        return filing?.let {
            val target = checkNotNull(initial.refileTarget(it)) { "No folder to file into" }
            repository.refile(keys, target, checkNotNull(operation), it.kind).notice(it.kind)
        }
    }

    private fun refreshFromServer(
        account: AccountId,
        initial: LiveMailState,
        action: LiveMailEvent?,
        operation: MailOperation,
    ) {
        if (action is LiveMailEvent.OpenAccount && (action.startup || initial.folder == null)) {
            rejectingPassword(account) { repository.refreshStartup(account, operation) }
        } else if (initial.searchScope == CachedSearchScope.UNIFIED_INBOX && initial.content == null) {
            refreshUnified(initial, operation)
        } else {
            rejectingPassword(account) { repository.refresh(account, initial.folder?.id, operation) }
        }
    }

    /** Reports a server's rejection of a stored password as [PasswordRejectedException] so the UI can offer a fix. */
    @Suppress("TooGenericExceptionCaught")
    private fun rejectingPassword(account: AccountId, refresh: () -> Unit) {
        try {
            refresh()
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            val rejected = manager.findById(account)?.isOAuth == false &&
                generateSequence<Throwable>(exception) { it.cause }.any { it is AuthenticationFailedException }
            throw if (rejected) PasswordRejectedException(account, exception) else exception
        }
    }

    /** Syncs every account's Inbox; one failing account does not stop the others, and its failure is reported. */
    private fun refreshUnified(initial: LiveMailState, operation: MailOperation) {
        var failure: Exception? = null
        for (account in initial.accounts) {
            operation.ensureActive()
            try {
                rejectingPassword(account.id) {
                    repository.refresh(
                        account.id,
                        repository.folderWithRole(account.id, FolderRole.INBOX)?.id,
                        operation,
                    )
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (@Suppress("TooGenericExceptionCaught") exception: Exception) {
                // Any account's failure is kept and rethrown after the other accounts have synced.
                operation.ensureActive()
                failure = failure ?: exception
            }
        }
        failure?.let { throw it }
    }

    private fun performFolderServerAction(
        account: AccountId,
        initial: LiveMailState,
        action: LiveMailEvent?,
        operation: MailOperation?,
    ) {
        if (action != LiveMailEvent.SearchOnServer && action != LiveMailEvent.LoadMore) return
        val folder = checkNotNull(initial.folder).id
        rejectingPassword(account) {
            if (action == LiveMailEvent.LoadMore) {
                repository.loadMore(account, folder, checkNotNull(operation))
            } else {
                repository.searchOnServer(account, folder, initial.query, checkNotNull(operation))
            }
        }
    }

    private fun readCache(initial: LiveMailState, uid: String?, operation: MailOperation? = null): LiveMailState {
        val account = checkNotNull(initial.account)
        val folders = repository.folders(account)
        // An account always shows a folder: one opened before its folders were known, or whose folder is gone,
        // shows its default folder (the Inbox), as Thunderbird does. A message is never looked up in another folder.
        val folder = initial.folder?.let { old ->
            if (old == UNIFIED_CARRIER_FOLDER) old else folders.find { it.id == old.id }
        } ?: repository.defaultFolder(account, folders).takeIf { uid == null }
        return initial.copy(
            accounts = manager.findAll(),
            sort = initial.sortContext()?.let { context ->
                scopedSorts.getOrPut(context) { sortPreferences?.read(context) ?: selectedSort }
            } ?: selectedSort,
            folders = folders,
            moveBlocked = folders.filterNot { repository.canAcceptMoves(account, it.id) }.map { it.id }.toSet(),
            archiveFolder = repository.refileTarget(account, RefileKind.ARCHIVE),
            trashFolder = repository.refileTarget(account, RefileKind.DELETE),
            draftsFolder = repository.editableDraftsFolder(account),
            spamFolder = repository.refileTarget(account, RefileKind.SPAM),
            pendingActions = if (initial.searchScope.spansAccounts) {
                manager.findAll().sumOf { repository.pendingFlags(it.id) }
            } else {
                repository.pendingFlags(account)
            },
            folder = folder,
            serverSearch = repository.canSearchOnServer(account),
            serverSearchFailed = false,
            moreMessages = folder != null && showsFolderPage(initial, folder, uid) &&
                repository.hasMoreMessages(account, folder.id),
            messages = if (initial.searchAllFolders) {
                emptyList()
            } else {
                folder?.let {
                    repository.search(account, it.id, initial.query) { operation?.ensureActive() }
                }.orEmpty()
            },
            searchHits = searchHits(initial, account, operation),
            content = if (uid != null && folder != null) repository.content(account, folder.id, uid) else null,
            busy = false,
        ).sortedForDisplay().retainListedSelection()
    }

    private fun searchHits(initial: LiveMailState, account: AccountId, operation: MailOperation?): List<CachedMailHit> {
        val allAccounts = { manager.findAll().map { it.id } }
        val active = { operation?.ensureActive() ?: Unit }
        return when {
            initial.searchScope == CachedSearchScope.FOLDER -> emptyList()
            initial.searchScope == CachedSearchScope.ACCOUNT -> repository.searchAccount(account, initial.query, active)
            initial.searchesEverywhere -> repository.searchAccounts(allAccounts(), initial.query, active)
            else -> repository.unifiedMessages(unifiedInboxSearch(), allAccounts(), initial.query, active)
        }
    }

    /**
     * Shows what an automatic check of [checked] stored, in place. Unlike a refresh it keeps the open message, its
     * source, the selection and the notice. It waits for any operation the user started, and reads again if the
     * screen changed while the cache was being read.
     */
    private fun showCheckedMail(checked: AccountId) {
        if (!state.value.lists(checked)) return
        checkedReload?.cancel()
        checkedReload = scope.launch {
            while (true) {
                val before = state.first { !it.busy }
                if (!before.lists(checked)) return@launch
                val loaded = withContext(Dispatchers.IO) { readCacheQuietly(before) } ?: return@launch
                if (state.value !== before) continue
                val open = before.content != null
                val shown = loaded.copy(
                    content = before.content,
                    source = before.source,
                    serverSearchFailed = before.serverSearchFailed,
                    moreMessages = if (open) before.moreMessages else loaded.moreMessages,
                )
                uiState = shown
                if (!open) clearOpenedInboxNotifications(shown)
                return@launch
            }
        }
    }

    /** A cache that cannot be read now leaves the screen as it is; the next refresh reports it. */
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun readCacheQuietly(shown: LiveMailState): LiveMailState? = try {
        readCache(shown, null)
    } catch (exception: Exception) {
        null
    }

    suspend fun flushForClose(): Boolean {
        while (true) {
            val pending = localWrite
            pending?.join()
            if (pending === localWrite) break
        }
        val saved = !localWriteFailed
        // First close exposes a failed write; a subsequent explicit close may leave the unchanged cache.
        localWriteFailed = false
        return saved
    }

    override fun close() {
        activeOperation?.cancelIn(scope)
        scope.cancel()
        formattedView.close()
    }
}

/** Whether the list on screen shows [checked]'s newly arrived mail; search results are left alone. */
internal fun LiveMailState.lists(checked: AccountId): Boolean = account != null && query.isBlank() &&
    (searchScope == CachedSearchScope.UNIFIED_INBOX || (checked == account && searchScope == CachedSearchScope.FOLDER))

/** Stands in for the folder of a unified list, which has no single folder; never read from a store. */
private val UNIFIED_CARRIER_FOLDER = MailFolder("unified_inbox", "Unified Inbox")

/** A failed server search is told with Thunderbird's own string by the screen, not with a notice. */
private fun serverSearchFailed(action: LiveMailEvent?, operation: MailOperation?, rejected: AccountId?) =
    action == LiveMailEvent.SearchOnServer && operation?.cancellationRequested != true && rejected == null

private fun failureNotice(action: LiveMailEvent?): String? = if (action == LiveMailEvent.SearchOnServer) {
    null
} else if (action is LiveMailEvent.Sort) {
    "Unable to save sort order. Your selection applies until this mailbox closes. Try again."
} else if (action is LiveMailEvent.Source) {
    "Unable to read this source page. Cached mail is retained."
} else {
    "Unable to complete the operation. Cached mail is retained. Check connection and account settings."
}

/** The server search runs on one folder's typed query, never on a message, a thread or a cross-folder search. */
private fun LiveMailState.canSearchOnServer(): Boolean =
    serverSearch && folder != null && content == null && !searchAllFolders && thread == null && query.isNotBlank() &&
        !busy

/** Only a plain folder list can be extended: not the unified inbox, a message, a thread or a search. */
private fun showsFolderPage(initial: LiveMailState, folder: MailFolder?, uid: String?): Boolean =
    folder != null && folder != UNIFIED_CARRIER_FOLDER && uid == null && !initial.searchAllFolders &&
        initial.query.isBlank() && initial.thread == null

/** The footer only extends the open folder's own list, not a message, a thread or a search. */
private fun LiveMailState.canLoadMore(): Boolean =
    moreMessages && folder != null && content == null && !searchAllFolders && thread == null && query.isBlank() &&
        !busy

private fun LiveMailState.searchingFor(action: LiveMailEvent?): Boolean =
    action !is LiveMailEvent.Source && (query.isNotBlank() || searchAllFolders)

private fun keepInitialOnFailure(action: LiveMailEvent?, operation: MailOperation?): Boolean =
    operation?.cancellationRequested == true || action is LiveMailEvent.Source

/**
 * The message the reader shows after the open one is filed away: the next or previous of the folder's list, or null to
 * return to the list. Only a plain folder list has an order to follow; a search, thread or other-folder return has
 * none.
 */
internal fun LiveMailState.neighbourAfterRemove(navigation: PostRemoveNavigation): String? {
    val opened = content?.summary?.id
    val plain = opened != null && returnFolder == null && returnAccount == null && !searchAllFolders && thread == null
    val index = if (plain) messages.indexOfFirst { it.id == opened } else -1
    val step = when (navigation) {
        PostRemoveNavigation.ReturnToMessageList -> 0
        PostRemoveNavigation.ShowPreviousMessage -> -1
        PostRemoveNavigation.ShowNextMessage -> 1
    }
    return if (index < 0 || step == 0) null else messages.getOrNull(index + step)?.id
}

/** Filing the open message closes it: the list the reader was opened from is shown again. */
private fun LiveMailState.afterOpenRefile(action: LiveMailEvent?): LiveMailState =
    if (action is LiveMailEvent.RefileOpen) forCachedReload() else this

private fun LiveMailState.forCachedReload(): LiveMailState = copy(
    account = returnAccount ?: account,
    folder = returnFolder ?: folder,
    returnAccount = null,
    returnFolder = null,
    content = null,
    source = null,
)

private const val UNSUBSCRIBE_UNAVAILABLE = "The unsubscribe link could not be opened."

internal const val PASSWORD_REJECTED_NOTICE =
    "The server rejected the saved password. Update the password in the incoming server settings."

/** A sync failed because the server refused the account's saved password; carries no server message. */
internal class PasswordRejectedException(
    val account: AccountId,
    cause: Throwable,
) : Exception("Password rejected", cause)
