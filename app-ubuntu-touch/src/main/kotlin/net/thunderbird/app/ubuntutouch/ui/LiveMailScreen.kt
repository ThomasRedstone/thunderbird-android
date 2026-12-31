package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableSet
import net.thunderbird.app.ubuntutouch.CachedMailHit
import net.thunderbird.app.ubuntutouch.MailContent
import net.thunderbird.app.ubuntutouch.MailMessageKey
import net.thunderbird.app.ubuntutouch.MailOperationStatus
import net.thunderbird.app.ubuntutouch.MailReaderHost
import net.thunderbird.app.ubuntutouch.MailSelectionAction
import net.thunderbird.app.ubuntutouch.MailSummary
import net.thunderbird.app.ubuntutouch.RefileKind
import net.thunderbird.app.ubuntutouch.ResponseMode
import net.thunderbird.app.ubuntutouch.canonicalMessageList
import net.thunderbird.app.ubuntutouch.readerSender
import net.thunderbird.app.ubuntutouch.readerSenderAddress
import net.thunderbird.app.ubuntutouch.rememberMailReaderHost
import net.thunderbird.app.ubuntutouch.saveRequest
import net.thunderbird.app.ubuntutouch.selectionLabel
import net.thunderbird.app.ubuntutouch.senderDisplayName
import net.thunderbird.app.ubuntutouch.senderPhotoUrl
import net.thunderbird.app.ubuntutouch.settings.UtMessageListSettings
import net.thunderbird.app.ubuntutouch.spansAccounts
import net.thunderbird.app.ubuntutouch.toLiveMailEvent
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.organism.AlertDialog
import net.thunderbird.components.ui.bolt.organism.banner.inline.InfoBannerInlineNotificationCard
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
    menu: ImmutableList<MailMenuEntry> = persistentListOf(),
    onEvent: (LiveMailEvent) -> Unit,
) {
    // The search app bar is open while the query is being typed; a typed query then shows the "Search results" page.
    var searching by remember(state.account, state.folder?.id) { mutableStateOf(false) }
    val listShown = state.folder != null && state.content == null && state.source == null
    val folderList = listShown && state.thread == null
    val canonicalShown = listShown && state.showsCanonicalList(messageListRenderer, canonicalState, onCanonicalEvent)
    // Thunderbird's selection bar replaces the app bar; the shared list draws it at the top of the list.
    val canonicalSelecting = canonicalShown && canonicalState is MessageListState.SelectingMessages
    // as in Thunderbird, the results page has no search icon: up clears the search, then a new one starts
    val onSearch: (() -> Unit)? = { searching = true }.takeIf { state.query.isBlank() }
    val listActions: @Composable RowScope.() -> Unit = {
        MailListActions(state, menu, canonicalState?.preferences, canonicalShown, onSearch, onEvent)
    }
    // the banner sits under the app bar, or under Thunderbird's selection bar at the top of the shared list
    val currentBanner by rememberUpdatedState(banner)
    val bannerSlot = remember { movableContentOf { currentBanner() } }
    val bar = listBar(folderList, canonicalSelecting, state.selection.active && !canonicalShown, searching, state.query)
    Column(Modifier.fillMaxSize()) {
        MailListTopBar(
            bar,
            state,
            openNavigation,
            onCompose,
            menu,
            onSearchEnd = { searching = false },
            listActions = listActions.takeIf { folderList },
            onEvent = onEvent,
        )
        if (!canonicalSelecting) bannerSlot()
        Box(Modifier.weight(1f)) {
            if (listShown) {
                MailListPage(
                    state,
                    folderList,
                    messageListRenderer,
                    canonicalState,
                    onCanonicalEvent,
                    header = {
                        if (canonicalSelecting) bannerSlot()
                        Column(
                            Modifier.padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) { MailboxStatus(state, onEvent) }
                        if (bar == ListBar.Results) MailSearchResultsHeader(state, onEvent)
                        MailListEmpty(state)
                    },
                    onEvent = onEvent,
                )
            } else {
                MailboxPage(state, onAddAccount, onSave, onMove, readerSettings, onEvent)
            }
            val listIdle = !state.selection.active && !searching
            if (folderList && onCompose != null && listIdle) {
                MailComposeButton(onCompose, Modifier.align(Alignment.BottomEnd))
            }
        }
    }
}

/** The shared Compose list shows once its state is for the open folder; until then the cached rows do. */
private fun LiveMailState.showsCanonicalList(
    renderer: MessageListContract.MessageListScreenRenderer?,
    canonicalState: MessageListState?,
    onCanonicalEvent: ((MessageListEvent) -> Unit)?,
): Boolean {
    val canonical = canonicalMessageList() ?: return false
    return renderer != null && onCanonicalEvent != null && canonicalState?.metadata?.folder == canonical.metadata.folder
}

/** A page that is not a list: the reader, the message source, or the mailbox before it has a folder. */
@Composable
private fun MailboxPage(
    state: LiveMailState,
    onAddAccount: (() -> Unit)?,
    onSave: ((MessageSaveEvent) -> Unit)?,
    onMove: ((MailMoveEvent.Open) -> Unit)?,
    readerSettings: UtMessageListSettings,
    onEvent: (LiveMailEvent) -> Unit,
) {
    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ReaderNavigationControls(state, onEvent)
        val content = state.content
        when {
            state.source != null ->
                MailSourceScreen(state.source, state.busy, onEvent, Modifier.weight(1f))

            content != null -> CachedReader(
                state,
                content,
                onSave,
                onMove,
                readerSettings,
                onEvent,
                Modifier.weight(1f),
            )

            // An account opens on its Inbox; it has no folder only until its folder list was fetched once.
            state.account != null -> if (!state.busy) TextBodyLarge(NO_FOLDERS_YET)

            // Accounts are picked in the drawer; the first one opens by itself.
            state.accounts.isEmpty() -> {
                TextBodyLarge("Add an account to get started.")
                if (onAddAccount != null) ButtonText("Set up account", onAddAccount)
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

/** An entry of the mailbox's overflow menu ("More options"). */
internal data class MailMenuEntry(val label: String, val onClick: () -> Unit)

internal const val NO_FOLDERS_YET = "No folders yet. Sync to fetch this account's folders."

/**
 * The mailbox's status under the top bar: the running operation with its cancel button, the last notice, and a banner
 * for flag changes not yet on the server. Navigation and Sync live in the top bar, folders in the drawer.
 */
@Composable
internal fun MailboxStatus(state: LiveMailState, onEvent: (LiveMailEvent) -> Unit) {
    MailOperationStatus(state.busy, state.canCancel, state.cancelling, "Cancel operation") {
        onEvent(LiveMailEvent.Cancel)
    }
    state.notice?.let { TextBodyLarge(it) }
    if (state.pendingActions > 0) LocalChangesBanner(state, onEvent)
}

@Composable
private fun LocalChangesBanner(state: LiveMailState, onEvent: (LiveMailEvent) -> Unit) {
    val spansAccounts = state.searchScope.spansAccounts
    InfoBannerInlineNotificationCard(
        title = "${state.pendingActions} local changes",
        supportingText = if (spansAccounts) {
            "Open an account to review or discard its local changes."
        } else {
            "Sync each changed folder to apply"
        },
        actions = {
            if (!spansAccounts) {
                ButtonText("Review local changes", { onEvent(LiveMailEvent.DiscardPending) }, enabled = !state.busy)
            }
            ButtonText("Sync queued changes", { onEvent(LiveMailEvent.SyncQueuedFlags) }, enabled = !state.busy)
        },
        modifier = Modifier.fillMaxWidth(),
    )
    if (state.confirmDiscard && !spansAccounts) {
        AlertDialog(
            title = "Discard local changes?",
            text = "Discard local changes and use the last cached server flags?",
            confirmText = "Discard changes",
            onConfirmClick = { onEvent(LiveMailEvent.ConfirmDiscard) },
            onDismissRequest = { onEvent(LiveMailEvent.CancelDiscard) },
            dismissText = "Keep changes",
            onDismissClick = { onEvent(LiveMailEvent.CancelDiscard) },
            confirmButtonEnabled = !state.busy,
        )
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

private fun accountLabel(state: LiveMailState, hit: CachedMailHit): String =
    "${state.accounts.find { it.id == hit.account }?.displayName ?: "Unavailable account"}\n"
