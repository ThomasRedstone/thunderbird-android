package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableSet
import net.thunderbird.app.ubuntutouch.CachedMailHit
import net.thunderbird.app.ubuntutouch.CachedSearchScope
import net.thunderbird.app.ubuntutouch.MAX_SEARCH_LENGTH
import net.thunderbird.app.ubuntutouch.MailContent
import net.thunderbird.app.ubuntutouch.MailMessageKey
import net.thunderbird.app.ubuntutouch.MailMessageRows
import net.thunderbird.app.ubuntutouch.MailOperationStatus
import net.thunderbird.app.ubuntutouch.MailReaderHost
import net.thunderbird.app.ubuntutouch.MailSelectionAction
import net.thunderbird.app.ubuntutouch.MailSelectionControls
import net.thunderbird.app.ubuntutouch.MailSummary
import net.thunderbird.app.ubuntutouch.RefileKind
import net.thunderbird.app.ubuntutouch.ResponseMode
import net.thunderbird.app.ubuntutouch.canonicalMessageList
import net.thunderbird.app.ubuntutouch.readerSender
import net.thunderbird.app.ubuntutouch.readerSenderAddress
import net.thunderbird.app.ubuntutouch.rememberMailReaderHost
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_action_back
import net.thunderbird.app.ubuntutouch.resources.ut_action_search
import net.thunderbird.app.ubuntutouch.resources.ut_message_list_empty
import net.thunderbird.app.ubuntutouch.resources.ut_search_everywhere
import net.thunderbird.app.ubuntutouch.resources.ut_search_no_results
import net.thunderbird.app.ubuntutouch.resources.ut_search_scope_account
import net.thunderbird.app.ubuntutouch.resources.ut_search_scope_folder
import net.thunderbird.app.ubuntutouch.resources.ut_unified_inbox
import net.thunderbird.app.ubuntutouch.saveRequest
import net.thunderbird.app.ubuntutouch.selectionLabel
import net.thunderbird.app.ubuntutouch.senderDisplayName
import net.thunderbird.app.ubuntutouch.senderPhotoUrl
import net.thunderbird.app.ubuntutouch.settings.UtMessageListSettings
import net.thunderbird.app.ubuntutouch.spansAccounts
import net.thunderbird.app.ubuntutouch.toLiveMailEvent
import net.thunderbird.components.ui.bolt.atom.button.ButtonIcon
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.icon.Icons
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.atom.text.TextTitleLarge
import net.thunderbird.components.ui.bolt.atom.textfield.TextFieldOutlined
import net.thunderbird.components.ui.bolt.organism.TopAppBar
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.mail.message.list.ui.MessageListContract
import net.thunderbird.feature.mail.message.list.ui.event.MessageListEvent
import net.thunderbird.feature.mail.message.list.ui.state.MessageListState
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderRemoteContent
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderRemoteContentChoice
import net.thunderbird.feature.mail.message.reader.api.ui.MessageReaderPage
import net.thunderbird.feature.mail.message.reader.api.ui.MessageReaderPageAction
import net.thunderbird.feature.mail.message.reader.api.ui.MessageReaderViewContract
import net.thunderbird.feature.mail.message.reader.api.ui.adjacentMessage
import net.thunderbird.feature.mail.message.reader.api.ui.readerActions
import net.thunderbird.feature.mail.message.reader.impl.ui.molecule.DefaultMessageReaderBottomSheet
import org.jetbrains.compose.resources.stringResource

@Composable
@Suppress("LongMethod") // Routes the mailbox, folder, reader and source views within one screen.
internal fun LiveMailScreen(
    state: LiveMailState,
    openNavigation: (() -> Unit)? = null,
    onCompose: (() -> Unit)? = null,
    banner: @Composable () -> Unit = {},
    onAddAccount: (() -> Unit)? = null,
    onSave: ((MessageSaveEvent) -> Unit)? = null,
    onMove: ((MailMoveEvent.Open) -> Unit)? = null,
    messageListRenderer: MessageListContract.MessageListScreenRenderer? = null,
    canonicalState: MessageListState? = null,
    onCanonicalEvent: ((MessageListEvent) -> Unit)? = null,
    readerSettings: UtMessageListSettings = UtMessageListSettings(),
    onEvent: (LiveMailEvent) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        MailTopAppBar(state, openNavigation, onCompose, onEvent)
        banner()
        Column(
            Modifier.weight(1f).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ReaderNavigationControls(state, onEvent)
            val content = state.content
            when {
                state.source != null -> MailSourceScreen(state.source, state.busy, onEvent, Modifier.weight(1f))

                content != null -> CachedReader(
                    state,
                    content,
                    onSave,
                    onMove,
                    readerSettings,
                    onEvent,
                    Modifier.weight(1f),
                )

                state.folder != null -> {
                    MailMessageList(
                        state,
                        onEvent,
                        messageListRenderer,
                        canonicalState,
                        onCanonicalEvent,
                        Modifier.weight(1f),
                    )
                }

                state.account != null -> {
                    if (state.folders.isEmpty() &&
                        !state.busy
                    ) {
                        TextBodyLarge("No cached folders. Refresh to discover folders.")
                    }
                    LazyColumn(Modifier.weight(1f)) {
                        items(state.folders, key = { it.id }) { folder ->
                            ButtonText(
                                folder.name,
                                { onEvent(LiveMailEvent.OpenFolder(folder)) },
                                Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("mailbox-folder-${folder.id}"),
                                enabled = !state.busy,
                            )
                        }
                    }
                }

                else -> {
                    if (state.accounts.isEmpty()) {
                        TextBodyLarge("Add an account to get started.")
                        if (onAddAccount != null) ButtonText("Set up account", onAddAccount)
                    }
                    LazyColumn(Modifier.weight(1f)) {
                        items(state.accounts, key = { it.id.toString() }) { account ->
                            ButtonText(
                                account.displayName,
                                { onEvent(LiveMailEvent.OpenAccount(account.id)) },
                                Modifier.fillMaxWidth().heightIn(min = 56.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
@Suppress("LongMethod", "CyclomaticComplexMethod") // Hosts the reader page with its prompts and pickers.
private fun CachedReader(
    state: LiveMailState,
    content: MailContent,
    onSave: ((MessageSaveEvent) -> Unit)?,
    onMove: ((MailMoveEvent.Open) -> Unit)?,
    settings: UtMessageListSettings,
    onEvent: (LiveMailEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmingDelete by remember(content.summary.id) { mutableStateOf(false) }
    var choosingMove by remember(content.summary.id) { mutableStateOf(false) }
    if (choosingMove) {
        MoveTargetPicker(
            state.canonicalFilings().targets,
            onPick = {
                choosingMove = false
                onEvent(LiveMailEvent.RefileOpen(RefileKind.MOVE, it))
            },
            onClose = { choosingMove = false },
            modifier = modifier,
        )
        return
    }
    if (confirmingDelete) {
        ReaderDeleteConfirmation(
            onConfirm = {
                confirmingDelete = false
                onEvent(LiveMailEvent.RefileOpen(RefileKind.DELETE))
            },
            onDismiss = { confirmingDelete = false },
        )
    }
    val ids = if (state.searchAllFolders) emptyList() else state.messages.map { it.id }
    val previous = adjacentMessage(ids, content.summary.id, -1)
    val next = adjacentMessage(ids, content.summary.id, 1)
    val saveRequest = state.saveRequest()
    val onEffect by rememberUpdatedState { effect: MessageReaderViewContract.Effect ->
        effect.toLiveMailEvent(content, previous, next)?.let(onEvent)
    }
    val (host, hostedAttachments, showActions) = rememberMailReaderHost(content) { onEffect(it) }
    var remoteChoice by remember(content.summary.id) { mutableStateOf(ReaderRemoteContentChoice.Undecided) }
    val hasRemoteImages by rememberHasRemoteImages(content.html)
    val pageContent =
        readerPageContent(
            state,
            content,
            previous != null,
            next != null,
            hostedAttachments,
            ReaderRemoteContent(hasRemoteImages, remoteChoice),
        ).copy(
            sender = settings.senderDisplayName(content.readerSender(), content.readerSenderAddress().orEmpty()),
            senderPhotoUrl = settings.senderPhotoUrl(content.readerSenderAddress()),
            fixedWidthFont = settings.fixedWidthFont,
            menu = state.readerMenu(settings.refileVisibility, canExport = onSave != null && saveRequest != null),
        )
    Column(modifier) {
        ReaderTools(state, onSave, onMove, onEvent, remoteChoice)
        MessageReaderPage(
            pageContent,
            Modifier.weight(1f),
            onAction = { action ->
                when {
                    action == MessageReaderPageAction.MOVE -> choosingMove = true

                    action == MessageReaderPageAction.DELETE &&
                        settings.readerDeleteNeedsConfirmation(content.summary.starred) -> confirmingDelete = true

                    action == MessageReaderPageAction.EXPORT_EML -> saveRequest?.let { onSave?.invoke(it) }

                    else -> onReaderAction(action, content, host, onEvent) { remoteChoice = it }
                }
            },
            onAttachment = onSave?.let { save ->
                { index ->
                    val attachment = content.attachments.getOrNull(index)
                    if (!state.busy && saveRequest != null && attachment != null) {
                        save(
                            MessageSaveEvent.PrepareAttachment(
                                MailMessageKey(saveRequest.account, saveRequest.folder, saveRequest.uid),
                                index,
                                attachment.displayName,
                                attachment.mimeType,
                            ),
                        )
                    }
                }
            },
        )
        if (showActions) {
            DefaultMessageReaderBottomSheet.Content(
                actions = pageContent.readerActions().toImmutableSet(),
                onClick = host::click,
                onDismiss = host::closeActions,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun onReaderAction(
    action: MessageReaderPageAction,
    content: MailContent,
    host: MailReaderHost,
    onEvent: (LiveMailEvent) -> Unit,
    onRemoteImages: (ReaderRemoteContentChoice) -> Unit,
) {
    when (action) {
        MessageReaderPageAction.DOWNLOAD -> onEvent(LiveMailEvent.Download)

        MessageReaderPageAction.TOGGLE_STAR ->
            onEvent(LiveMailEvent.ChangeFlag(Flag.FLAGGED, !content.summary.starred))

        // Thunderbird returns to the list after marking unread (its default `messageViewPostMarkAsUnreadNavigation`).
        MessageReaderPageAction.TOGGLE_READ -> onEvent(
            LiveMailEvent.ChangeFlag(Flag.SEEN, content.summary.unread, returnToList = !content.summary.unread),
        )

        MessageReaderPageAction.OPEN_ACTIONS -> host.openActions()

        MessageReaderPageAction.DELETE -> onEvent(LiveMailEvent.RefileOpen(RefileKind.DELETE))

        MessageReaderPageAction.ARCHIVE -> onEvent(LiveMailEvent.RefileOpen(RefileKind.ARCHIVE))

        MessageReaderPageAction.MOVE -> Unit

        MessageReaderPageAction.UNSUBSCRIBE -> onEvent(LiveMailEvent.Unsubscribe)

        // Thunderbird's "Show headers" opens the message source, which starts with the headers.
        MessageReaderPageAction.SHOW_HEADERS -> onEvent(LiveMailEvent.Source())

        MessageReaderPageAction.EDIT_AS_NEW -> onEvent(LiveMailEvent.Respond(ResponseMode.EDIT_AS_NEW))

        MessageReaderPageAction.EXPORT_EML -> Unit

        // The screen shows the folder picker before this is reached.
        MessageReaderPageAction.SHOW_REMOTE_IMAGES -> onRemoteImages(ReaderRemoteContentChoice.Allowed)

        MessageReaderPageAction.KEEP_REMOTE_IMAGES_BLOCKED -> onRemoteImages(ReaderRemoteContentChoice.Blocked)
    }
}

@Composable
internal fun MailboxControls(state: LiveMailState, onEvent: (LiveMailEvent) -> Unit) {
    if (state.account != null) {
        ButtonText(stringResource(Res.string.ut_action_back), { onEvent(LiveMailEvent.Back) }, enabled = !state.busy)
        ButtonText(
            if (state.folder == null) "Refresh folders" else "Sync folder",
            { onEvent(LiveMailEvent.Refresh) },
            enabled = !state.busy,
        )
    }
    MailOperationStatus(state.busy, state.canCancel, state.cancelling, "Cancel operation") {
        onEvent(LiveMailEvent.Cancel)
    }
    if (state.pendingActions >
        0
    ) {
        TextBodyLarge("${state.pendingActions} local changes · Sync each changed folder to apply")
    }
    state.notice?.let { TextBodyLarge(it) }
    if (state.pendingActions > 0) {
        ButtonText("Sync queued changes", { onEvent(LiveMailEvent.SyncQueuedFlags) }, enabled = !state.busy)
        if (state.searchScope.spansAccounts) {
            TextBodyLarge("Open an account to review or discard its local changes.")
        } else if (state.confirmDiscard) {
            TextBodyLarge("Discard local changes and use the last cached server flags?")
            ButtonText("Discard changes", { onEvent(LiveMailEvent.ConfirmDiscard) }, enabled = !state.busy)
            ButtonText("Keep changes", { onEvent(LiveMailEvent.CancelDiscard) }, enabled = !state.busy)
        } else {
            ButtonText("Review local changes", { onEvent(LiveMailEvent.DiscardPending) }, enabled = !state.busy)
        }
    }
}

@Composable
private fun MailMessageList(
    state: LiveMailState,
    onEvent: (LiveMailEvent) -> Unit,
    messageListRenderer: MessageListContract.MessageListScreenRenderer?,
    canonicalState: MessageListState?,
    onCanonicalEvent: ((MessageListEvent) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    var editing by remember("${state.account}/${state.folder?.id}") { mutableStateOf(TextFieldValue(state.query)) }
    val focusManager = LocalFocusManager.current
    val canonicalListShown = messageListRenderer != null && state.canonicalMessageList() != null
    Column(modifier) {
        TextTitleLarge(
            when (state.searchScope) {
                CachedSearchScope.FOLDER -> checkNotNull(state.folder).name
                CachedSearchScope.ACCOUNT -> "All cached folders"
                CachedSearchScope.ALL_ACCOUNTS -> "All cached accounts"
                CachedSearchScope.UNIFIED_INBOX -> stringResource(Res.string.ut_unified_inbox)
            },
        )
        SearchAndSortControls(state, onEvent)
        // The shared list has its own selection (long press and Thunderbird's toolbar); these buttons serve the
        // plain fallback list and cached search results only.
        if (!canonicalListShown) MailSelectionControls(state, onEvent)
        TextFieldOutlined(
            value = editing,
            onValueChange = { editing = it.copy(text = it.text.take(MAX_SEARCH_LENGTH)) },
            label = stringResource(Res.string.ut_action_search),
            modifier = Modifier.fillMaxWidth().testTag("mail-search-field"),
            isEnabled = !state.busy,
        )
        Row {
            ButtonText(stringResource(Res.string.ut_action_search), {
                focusManager.clearFocus()
                onEvent(LiveMailEvent.Search(editing.text))
            }, Modifier.testTag("mail-search-submit"), enabled = !state.busy)
            ButtonText("Clear search", {
                editing = TextFieldValue("")
                focusManager.clearFocus()
                onEvent(LiveMailEvent.Search(""))
            }, enabled = !state.busy)
        }
        ServerSearchControls(state, onEvent)
        val count = if (state.searchAllFolders) state.searchHits.size else state.messages.size
        if (state.query.isNotBlank()) {
            TextBodyLarge(
                "$count cached matches · ${state.searchScopeLabel()}",
            )
        }
        TextBodyLarge("Offline search · Uncached text, HTML and attachments are not searched")
        if (count == 0 && !state.busy) {
            TextBodyLarge(
                if (state.query.isBlank()) {
                    stringResource(Res.string.ut_message_list_empty)
                } else {
                    stringResource(Res.string.ut_search_no_results)
                },
            )
        }
        MailMessageRows(state, onEvent, messageListRenderer, canonicalState, onCanonicalEvent, Modifier.weight(1f))
    }
}

internal fun messageLabel(message: MailSummary): String =
    "${if (message.starred) "Starred · " else ""}${if (message.unread) "Unread · " else ""}" +
        "${message.subject}\n${message.sender}"

@Composable
internal fun SearchResultButton(state: LiveMailState, hit: CachedMailHit, onEvent: (LiveMailEvent) -> Unit) {
    ButtonText(
        selectionLabel(state, MailMessageKey(hit.account, hit.folder.id, hit.message.id)) +
            "${if (state.searchScope.spansAccounts) accountLabel(state, hit) else ""}" +
            "${hit.folder.name}\n${messageLabel(hit.message)}",
        {
            onEvent(
                if (state.selection.active) {
                    LiveMailEvent.Selection(
                        MailSelectionAction.Toggle(MailMessageKey(hit.account, hit.folder.id, hit.message.id)),
                    )
                } else {
                    LiveMailEvent.OpenSearchResult(hit)
                },
            )
        },
        Modifier.fillMaxWidth().heightIn(min = 64.dp),
        enabled = !state.busy,
    )
}

@Composable
private fun SearchAndSortControls(state: LiveMailState, onEvent: (LiveMailEvent) -> Unit) {
    val busy = state.busy
    // Typing in the Unified Inbox searches every account, as "Search everywhere" does; its own list is one tap away.
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        if (state.searchScope == CachedSearchScope.UNIFIED_INBOX) {
            ButtonText(stringResource(Res.string.ut_unified_inbox), {
                onEvent(LiveMailEvent.SearchScope(CachedSearchScope.UNIFIED_INBOX))
            }, Modifier.testTag("search-scope-unified"), enabled = !busy)
        } else {
            ButtonText(stringResource(Res.string.ut_search_scope_folder), {
                onEvent(LiveMailEvent.SearchScope(CachedSearchScope.FOLDER))
            }, Modifier.testTag("search-scope-folder"), enabled = !busy)
            ButtonText(stringResource(Res.string.ut_search_scope_account), {
                onEvent(LiveMailEvent.SearchScope(CachedSearchScope.ACCOUNT))
            }, Modifier.testTag("search-scope-account"), enabled = !busy)
        }
        ButtonText(stringResource(Res.string.ut_search_everywhere), {
            onEvent(LiveMailEvent.SearchScope(CachedSearchScope.ALL_ACCOUNTS))
        }, Modifier.testTag("search-scope-everywhere"), enabled = !busy)
    }
    MailSortControl(state.sort, enabled = !busy) { onEvent(LiveMailEvent.Sort(it)) }
}

@Composable
private fun LiveMailState.searchScopeLabel(): String = when {
    searchesEverywhere -> stringResource(Res.string.ut_search_everywhere)
    searchScope == CachedSearchScope.FOLDER -> stringResource(Res.string.ut_search_scope_folder)
    searchScope == CachedSearchScope.ACCOUNT -> stringResource(Res.string.ut_search_scope_account)
    else -> stringResource(Res.string.ut_unified_inbox)
}

private fun accountLabel(state: LiveMailState, hit: CachedMailHit): String =
    "${state.accounts.find { it.id == hit.account }?.displayName ?: "Unavailable account"}\n"

@Composable
private fun MailTopAppBar(
    state: LiveMailState,
    openNavigation: (() -> Unit)?,
    onCompose: (() -> Unit)?,
    onEvent: (LiveMailEvent) -> Unit,
) {
    val title = state.folder?.name
        ?: state.accounts.firstOrNull { it.id == state.account }?.displayName
        ?: "Mailboxes"
    val actions: @Composable RowScope.() -> Unit = {
        if (state.account != null) {
            ButtonIcon(
                onClick = { onEvent(LiveMailEvent.Refresh) },
                imageVector = Icons.Outlined.Sync,
                contentDescription = "Sync",
            )
        }
        if (onCompose != null) {
            ButtonIcon(onClick = onCompose, imageVector = Icons.Outlined.Add, contentDescription = "Write message")
        }
    }
    if (openNavigation != null) {
        // The shared menu-button bar has no description for its icon; a screen reader needs one to name the button.
        TopAppBar(
            title = title,
            navigationIcon = {
                ButtonIcon(
                    onClick = openNavigation,
                    imageVector = Icons.Outlined.Menu,
                    // The drawer's entries do nothing while an operation runs: show that rather than drop the tap.
                    enabled = !state.busy,
                    contentDescription = "Open navigation",
                    modifier = Modifier.testTag("TopAppBarMenuButton"),
                )
            },
            actions = actions,
        )
    } else {
        TopAppBar(title = title, actions = actions)
    }
}
