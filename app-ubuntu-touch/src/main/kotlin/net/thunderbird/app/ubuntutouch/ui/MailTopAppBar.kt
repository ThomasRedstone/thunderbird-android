package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import kotlinx.collections.immutable.ImmutableList
import net.thunderbird.app.ubuntutouch.displayName
import net.thunderbird.components.ui.bolt.atom.DropdownMenuBox
import net.thunderbird.components.ui.bolt.atom.button.ButtonIcon
import net.thunderbird.components.ui.bolt.atom.icon.Icons
import net.thunderbird.components.ui.bolt.organism.TopAppBar

@Composable
@Suppress("LongMethod") // The bar's navigation icon, its actions and the overflow menu.
internal fun MailTopAppBar(
    state: LiveMailState,
    openNavigation: (() -> Unit)?,
    onCompose: (() -> Unit)?,
    menu: ImmutableList<MailMenuEntry>,
    onEvent: (LiveMailEvent) -> Unit,
    listActions: (@Composable RowScope.() -> Unit)? = null,
) {
    val title = state.folder?.displayName
        ?: state.accounts.firstOrNull { it.id == state.account }?.displayName
        ?: "Mailboxes"
    // The folder list brings its own actions (search, sort, overflow); the compose button floats over it.
    val actions: @Composable RowScope.() -> Unit = listActions ?: {
        if (state.account != null) {
            // Syncs the folder list and the open folder (Thunderbird's "Check mail"); disabled while an operation runs.
            ButtonIcon(
                onClick = { onEvent(LiveMailEvent.Refresh) },
                imageVector = Icons.Outlined.Sync,
                enabled = !state.busy,
                contentDescription = "Sync",
            )
        }
        if (onCompose != null) {
            ButtonIcon(onClick = onCompose, imageVector = Icons.Outlined.Add, contentDescription = "Write message")
        }
        if (menu.isNotEmpty()) MailOverflowMenu(menu)
    }
    // Like Thunderbird, a message, a conversation or a message's source shows the up arrow instead of the drawer.
    val nested = state.content != null || state.thread != null || state.source != null
    if (nested && state.account != null) {
        TopAppBar(
            title = title,
            navigationIcon = {
                ButtonIcon(
                    onClick = { onEvent(LiveMailEvent.Back) },
                    imageVector = Icons.Outlined.ArrowBack,
                    enabled = !state.busy,
                    contentDescription = "Navigate up",
                )
            },
            actions = actions,
        )
    } else if (openNavigation != null) {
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

@Composable
internal fun MailOverflowMenu(menu: ImmutableList<MailMenuEntry>) {
    var expanded by remember { mutableStateOf(false) }
    DropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        options = menu,
        onItemSelected = { entry ->
            expanded = false
            entry.onClick()
        },
        optionToString = { it.label },
    ) {
        ButtonIcon(
            onClick = { expanded = true },
            imageVector = Icons.Outlined.MoreVert,
            contentDescription = "More options",
        )
    }
}
