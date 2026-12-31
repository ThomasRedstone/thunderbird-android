package net.thunderbird.app.ubuntutouch

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.thunderbird.app.ubuntutouch.ui.LiveMailEvent
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.components.ui.bolt.organism.drawer.ModalDrawerSheet
import net.thunderbird.components.ui.bolt.organism.drawer.ModalNavigationDrawer
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.UnifiedAccountId
import net.thunderbird.feature.mail.folder.FolderRole
import net.thunderbird.feature.navigation.drawer.dropdown.FolderDrawerState
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.UnifiedDisplayFolder
import net.thunderbird.feature.navigation.drawer.dropdown.ui.DrawerView
import org.koin.compose.koinInject

/** Thunderbird's account and folder drawer, fed from the mailbox projection of the protected cache. */
@Composable
internal fun MailNavigationDrawer(
    state: LiveMailState,
    onEvent: (LiveMailEvent) -> Unit,
    onAccounts: () -> Unit,
    onAddAccount: () -> Unit = onAccounts,
    onSettings: () -> Unit = onAccounts,
    /** Opens the account's Outbox, which lives with the composer's drafts, as Android opens it from the drawer. */
    onOutbox: (AccountId) -> Unit = {},
    content: @Composable (openDrawer: () -> Unit) -> Unit,
) {
    val source = koinInject<UtDrawerSource>()
    val current by rememberUpdatedState(state)
    val dispatch by rememberUpdatedState(onEvent)
    // Messages and pending actions change unread counts; the cache is read off the UI thread.
    LaunchedEffect(source, state.accounts, state.account, state.folders, state.messages, state.pendingActions) {
        withContext(Dispatchers.IO) { source.publish(state) }
    }
    // Thunderbird always shows an account; open the first one once, as its default account.
    var openedDefault by remember { mutableStateOf(false) }
    LaunchedEffect(state.account, state.accounts, state.busy) {
        val first = state.accounts.firstOrNull()
        val idle = state.account == null && !state.busy
        if (!openedDefault && idle && first != null) {
            openedDefault = true
            dispatch(LiveMailEvent.OpenAccount(first.id, startup = true))
        }
    }
    LaunchedEffect(source) {
        source.refreshRequests.collect { if (!current.busy) dispatch(LiveMailEvent.Refresh) }
    }
    ModalNavigationDrawer(
        modifier = Modifier.fillMaxSize(),
        drawerContent = { closeDrawer ->
            ModalDrawerSheet {
                DrawerView(
                    drawerState = state.drawerState(source),
                    openAccount = { accountId ->
                        // The unified account only switches the drawer's folder list; its Inbox opens the list.
                        if (!current.busy && accountId != current.account && accountId != UnifiedAccountId) {
                            dispatch(LiveMailEvent.OpenAccount(accountId))
                        }
                    },
                    openFolder = { accountId, folderId ->
                        val folder = source.folder(accountId, folderId)
                        if (folder?.id == OUTBOX_DRAWER_FOLDER) {
                            onOutbox(accountId)
                        } else {
                            openFolder(current, accountId, folder, dispatch)
                        }
                    },
                    openUnifiedFolder = { role ->
                        if (!current.busy && role == FolderRole.INBOX) dispatch(LiveMailEvent.OpenUnifiedInbox)
                    },
                    openSettings = onSettings,
                    openAddAccount = onAddAccount,
                    closeDrawer = closeDrawer,
                )
            }
        },
        content = content,
    )
}

/** Opens a mailbox folder from the drawer: in the open account, or by opening its account on it. */
private fun openFolder(
    current: LiveMailState,
    accountId: AccountId,
    folder: MailFolder?,
    dispatch: (LiveMailEvent) -> Unit,
) {
    when {
        current.busy || folder == null -> Unit
        accountId == current.account -> dispatch(LiveMailEvent.OpenFolder(folder))
        else -> dispatch(LiveMailEvent.OpenAccount(accountId, folder = folder))
    }
}

private fun LiveMailState.drawerState(source: UtDrawerSource): FolderDrawerState =
    if (searchScope == CachedSearchScope.UNIFIED_INBOX) {
        FolderDrawerState(UnifiedAccountId, UnifiedDisplayFolder.idOf(FolderRole.INBOX))
    } else {
        FolderDrawerState(
            selectedAccountId = account,
            selectedFolderId = account?.let { source.drawerFolderId(it, folder) },
        )
    }
