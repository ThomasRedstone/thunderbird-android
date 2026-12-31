package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import net.thunderbird.app.ubuntutouch.CachedSearchScope
import net.thunderbird.app.ubuntutouch.FolderActionRequest
import net.thunderbird.app.ubuntutouch.MAX_MAIL_SELECTION
import net.thunderbird.app.ubuntutouch.MAX_SEARCH_LENGTH
import net.thunderbird.app.ubuntutouch.MailSelectionAction
import net.thunderbird.app.ubuntutouch.event
import net.thunderbird.app.ubuntutouch.folderActions
import net.thunderbird.app.ubuntutouch.needsConfirmation
import net.thunderbird.app.ubuntutouch.request
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_action_empty_spam
import net.thunderbird.app.ubuntutouch.resources.ut_action_empty_trash
import net.thunderbird.app.ubuntutouch.resources.ut_action_mark_all_read
import net.thunderbird.app.ubuntutouch.resources.ut_action_mark_read
import net.thunderbird.app.ubuntutouch.resources.ut_action_mark_unread
import net.thunderbird.app.ubuntutouch.resources.ut_action_remove_star
import net.thunderbird.app.ubuntutouch.resources.ut_action_search
import net.thunderbird.app.ubuntutouch.resources.ut_action_star
import net.thunderbird.app.ubuntutouch.resources.ut_message_list_empty
import net.thunderbird.app.ubuntutouch.resources.ut_search_everywhere
import net.thunderbird.app.ubuntutouch.resources.ut_search_no_results
import net.thunderbird.app.ubuntutouch.resources.ut_search_results
import net.thunderbird.app.ubuntutouch.resources.ut_search_scope_account
import net.thunderbird.app.ubuntutouch.resources.ut_search_scope_folder
import net.thunderbird.app.ubuntutouch.resources.ut_unified_inbox
import net.thunderbird.components.ui.bolt.atom.Surface
import net.thunderbird.components.ui.bolt.atom.button.ButtonFloatingAction
import net.thunderbird.components.ui.bolt.atom.button.ButtonIcon
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.icon.Icons
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.atom.textfield.TextFieldOutlined
import net.thunderbird.components.ui.bolt.organism.TopAppBar
import net.thunderbird.components.ui.bolt.theme.BoltTheme
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.mail.message.list.preferences.MessageListPreferences
import org.jetbrains.compose.resources.stringResource

/*
 * The message list's chrome as Thunderbird's list has it: search, sort and an overflow menu in the app bar, a search
 * app bar that leads to a "Search results" page, a contextual app bar while selecting, and the compose button.
 */

internal const val MAIL_SEARCH_FIELD_TEST_TAG = "mail-search-field"
internal const val MAIL_SEARCH_SUBMIT_TEST_TAG = "mail-search-submit"
internal const val SELECT_ALL = "Select all"
internal const val SELECT_MESSAGES = "Select messages"
internal const val SYNC_FOLDER = "Sync folder"
internal const val CLOSE_SEARCH = "Close search"
internal const val CLEAR_SEARCH = "Clear search"
internal const val WRITE_MESSAGE = "Write message"

/** The list's app bar actions: search (not on the results page), the sort menu and the overflow menu. */
@Composable
internal fun MailListActions(
    state: LiveMailState,
    menu: ImmutableList<MailMenuEntry>,
    preferences: MessageListPreferences?,
    canonicalList: Boolean,
    onSearch: (() -> Unit)?,
    onEvent: (LiveMailEvent) -> Unit,
) {
    if (onSearch != null) {
        ButtonIcon(
            onClick = onSearch,
            imageVector = Icons.Outlined.Search,
            enabled = !state.busy,
            contentDescription = stringResource(Res.string.ut_action_search),
        )
    }
    MailSortMenu(state.sort, enabled = !state.busy) { onEvent(LiveMailEvent.Sort(it)) }
    MailListOverflow(state, menu, preferences, canonicalList, onEvent)
}

/** The labels of the folder actions, read from the string resources. */
internal data class FolderActionLabels(val markAllRead: String, val emptyTrash: String, val emptySpam: String)

/**
 * The list's overflow entries in Thunderbird's order: select all, the open folder's own actions, then sync. The plain
 * list has no long press, so it also offers to start selecting. [onRequest] receives a folder action to confirm or run.
 */
internal fun LiveMailState.listMenuEntries(
    labels: FolderActionLabels,
    canonicalList: Boolean,
    onRequest: (FolderActionRequest) -> Unit,
    onEvent: (LiveMailEvent) -> Unit,
): List<MailMenuEntry> = buildList {
    fun select(action: MailSelectionAction) = onEvent(LiveMailEvent.Selection(action))
    if (messages.isNotEmpty() || searchHits.isNotEmpty()) {
        add(
            MailMenuEntry(SELECT_ALL) {
                if (!selection.active) select(MailSelectionAction.Start)
                select(MailSelectionAction.All)
            },
        )
        if (!canonicalList) add(MailMenuEntry(SELECT_MESSAGES) { select(MailSelectionAction.Start) })
    }
    val actions = folderActions()
    if (actions.markAllRead) add(MailMenuEntry(labels.markAllRead) { onRequest(FolderActionRequest.MarkAllRead) })
    actions.empty?.let { kind ->
        val request = kind.request()
        val label = if (request == FolderActionRequest.EmptySpam) labels.emptySpam else labels.emptyTrash
        add(MailMenuEntry(label) { onRequest(request) })
    }
    // Thunderbird's "Check mail": the folder list and the open folder.
    if (account != null) add(MailMenuEntry(SYNC_FOLDER) { onEvent(LiveMailEvent.Refresh) })
}

@Composable
private fun MailListOverflow(
    state: LiveMailState,
    menu: ImmutableList<MailMenuEntry>,
    preferences: MessageListPreferences?,
    canonicalList: Boolean,
    onEvent: (LiveMailEvent) -> Unit,
) {
    var pending by remember { mutableStateOf<FolderActionRequest?>(null) }
    val labels = FolderActionLabels(
        markAllRead = stringResource(Res.string.ut_action_mark_all_read),
        emptyTrash = stringResource(Res.string.ut_action_empty_trash),
        emptySpam = stringResource(Res.string.ut_action_empty_spam),
    )
    val entries = state.listMenuEntries(labels, canonicalList, onRequest = { request ->
        if (request.needsConfirmation(preferences)) pending = request else onEvent(request.event())
    }, onEvent) + menu
    MailOverflowMenu(entries.toImmutableList())
    pending?.let { request ->
        FolderActionConfirmationDialog(
            request = request,
            onConfirm = {
                pending = null
                onEvent(request.event())
            },
            onDismiss = { pending = null },
        )
    }
}

/** Thunderbird's search app bar: up, the query field and the search action. */
@Composable
internal fun MailSearchBar(initial: String, busy: Boolean, onSearch: (String) -> Unit, onClose: () -> Unit) {
    var editing by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(focus) { focus.requestFocus() }
    val label = stringResource(Res.string.ut_action_search)
    Surface(Modifier.fillMaxWidth().height(APP_BAR_HEIGHT), color = BoltTheme.colors.surfaceContainer) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            ButtonIcon(onClick = onClose, imageVector = Icons.Outlined.ArrowBack, contentDescription = CLOSE_SEARCH)
            TextFieldOutlined(
                value = editing,
                onValueChange = { editing = it.copy(text = it.text.take(MAX_SEARCH_LENGTH)) },
                label = label,
                modifier = Modifier.weight(1f).focusRequester(focus).testTag(MAIL_SEARCH_FIELD_TEST_TAG),
                isEnabled = !busy,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (!busy) onSearch(editing.text) }),
            )
            ButtonIcon(
                onClick = { onSearch(editing.text) },
                imageVector = Icons.Outlined.Search,
                modifier = Modifier.testTag(MAIL_SEARCH_SUBMIT_TEST_TAG),
                enabled = !busy,
                contentDescription = label,
            )
        }
    }
}

/** The "Search results" app bar: up clears the search; sort and the overflow stay. */
@Composable
internal fun MailSearchResultsBar(onClear: () -> Unit, busy: Boolean, actions: @Composable () -> Unit) {
    TopAppBar(
        title = stringResource(Res.string.ut_search_results),
        navigationIcon = {
            ButtonIcon(
                onClick = onClear,
                imageVector = Icons.Outlined.ArrowBack,
                enabled = !busy,
                contentDescription = CLEAR_SEARCH,
            )
        },
        actions = { actions() },
    )
}

/** Above the results: where the search looked, how many cached messages matched, and what it cannot see. */
@Composable
internal fun MailSearchResultsHeader(state: LiveMailState, onEvent: (LiveMailEvent) -> Unit) {
    val busy = state.busy
    Column(Modifier.padding(horizontal = 16.dp)) {
        // Typing in the Unified Inbox searches every account, as "Search everywhere" does; its own list is a tap away.
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
        TextBodyLarge("${state.listedCount} cached matches · ${state.searchScopeLabel()}")
        TextBodyLarge("Offline search · Uncached text, HTML and attachments are not searched")
        if (state.listedCount == 0 && !busy) TextBodyLarge(stringResource(Res.string.ut_search_no_results))
    }
}

/** The empty folder's line, where Thunderbird shows its empty list. */
@Composable
internal fun MailListEmpty(state: LiveMailState) {
    if (state.listedCount == 0 && !state.busy && state.query.isBlank()) {
        TextBodyLarge(stringResource(Res.string.ut_message_list_empty), Modifier.padding(16.dp))
    }
}

/** How many rows the list shows: search hits across folders, or the open folder's messages. */
internal val LiveMailState.listedCount: Int get() = if (searchAllFolders) searchHits.size else messages.size

@Composable
private fun LiveMailState.searchScopeLabel(): String = when {
    searchesEverywhere -> stringResource(Res.string.ut_search_everywhere)
    searchScope == CachedSearchScope.FOLDER -> stringResource(Res.string.ut_search_scope_folder)
    searchScope == CachedSearchScope.ACCOUNT -> stringResource(Res.string.ut_search_scope_account)
    else -> stringResource(Res.string.ut_unified_inbox)
}

/**
 * The contextual app bar of the plain list (cached search results across folders), shaped as Thunderbird's selection
 * bar: cancel, the count, and the actions on the selection.
 */
@Composable
internal fun MailSelectionTopBar(state: LiveMailState, onEvent: (LiveMailEvent) -> Unit) {
    fun select(action: MailSelectionAction) = onEvent(LiveMailEvent.Selection(action))
    val canApply = !state.busy && state.selection.keys.isNotEmpty()
    TopAppBar(
        title = "${state.selection.keys.size} selected",
        navigationIcon = {
            ButtonIcon(
                onClick = { select(MailSelectionAction.Clear) },
                imageVector = Icons.Outlined.Close,
                enabled = !state.busy,
                contentDescription = "Cancel selection",
            )
        },
        actions = {
            ButtonIcon(
                onClick = { select(MailSelectionAction.All) },
                imageVector = Icons.Outlined.CheckCircle,
                enabled = !state.busy,
                contentDescription = "Select listed (up to $MAX_MAIL_SELECTION)",
            )
            listOf(
                Triple(Flag.SEEN, true, Icons.Outlined.MarkEmailRead) to Res.string.ut_action_mark_read,
                Triple(Flag.SEEN, false, Icons.Outlined.MarkEmailUnread) to Res.string.ut_action_mark_unread,
                Triple(Flag.FLAGGED, true, Icons.Outlined.Star) to Res.string.ut_action_star,
                Triple(Flag.FLAGGED, false, Icons.Filled.Star) to Res.string.ut_action_remove_star,
            ).forEach { (action, label) ->
                val (flag, value, icon) = action
                ButtonIcon(
                    onClick = { select(MailSelectionAction.ApplyFlag(flag, value)) },
                    imageVector = icon,
                    enabled = canApply,
                    contentDescription = stringResource(label),
                )
            }
        },
    )
}

/** Thunderbird's compose button at the list's bottom end. */
@Composable
internal fun MailComposeButton(onCompose: () -> Unit, modifier: Modifier = Modifier) {
    ButtonFloatingAction(
        onClick = onCompose,
        imageVector = Icons.Outlined.Edit,
        contentDescription = WRITE_MESSAGE,
        modifier = modifier.padding(16.dp),
    )
}

private val APP_BAR_HEIGHT = 64.dp
