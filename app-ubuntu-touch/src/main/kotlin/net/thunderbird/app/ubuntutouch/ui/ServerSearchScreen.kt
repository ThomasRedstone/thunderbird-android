package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import net.thunderbird.app.ubuntutouch.MailContent
import net.thunderbird.app.ubuntutouch.MaliitKeyboard
import net.thunderbird.app.ubuntutouch.readerAttachments
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_action_back
import net.thunderbird.app.ubuntutouch.resources.ut_action_cancel
import net.thunderbird.app.ubuntutouch.resources.ut_action_remote_search
import net.thunderbird.app.ubuntutouch.resources.ut_action_search
import net.thunderbird.app.ubuntutouch.resources.ut_search_no_results
import net.thunderbird.app.ubuntutouch.resources.ut_search_results
import net.thunderbird.app.ubuntutouch.resources.ut_search_sending_query
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.atom.text.TextTitleLarge
import net.thunderbird.components.ui.bolt.atom.textfield.TextFieldOutlined
import net.thunderbird.feature.mail.message.reader.api.ui.MessageReaderPage
import net.thunderbird.feature.mail.message.reader.api.ui.MessageReaderPageContent
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ServerSearchScreen(
    state: ServerSearchState,
    onEvent: (ServerSearchEvent) -> Unit,
    keyboard: MaliitKeyboard? = null,
) {
    val height = keyboard?.height?.collectAsState()?.value ?: 0
    val windowHeight = LocalWindowInfo.current.containerSize.height.coerceAtLeast(0)
    val inset = with(LocalDensity.current) { height.coerceIn(0, windowHeight).toDp() }
    Column(
        Modifier.fillMaxSize().padding(16.dp).padding(bottom = inset),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextTitleLarge(stringResource(Res.string.ut_action_remote_search))
        if (state.account != null) TextBodyLarge("${state.accountName} · ${state.folder?.name.orEmpty()}")
        state.notice?.let { TextBodyLarge(it) }
        if (state.busy) {
            TextBodyLarge(if (state.cancelling) "Cancelling…" else stringResource(Res.string.ut_search_sending_query))
            ButtonText(stringResource(Res.string.ut_action_cancel), {
                onEvent(ServerSearchEvent.Cancel)
            }, enabled = !state.cancelling)
        }
        val content = state.content
        if (content != null) {
            ButtonText(stringResource(Res.string.ut_action_back), {
                onEvent(ServerSearchEvent.Back)
            }, enabled = !state.busy)
            ServerSearchReader(content, state.accountName, state.busy, Modifier.weight(1f))
        } else {
            val results = state.results
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ServerSearchForm(state, onEvent, keyboard)
                    }
                }
                if (results != null) {
                    item {
                        TextTitleLarge(stringResource(Res.string.ut_search_results))
                        if (results.messages.isEmpty()) TextBodyLarge(stringResource(Res.string.ut_search_no_results))
                        TextBodyLarge(
                            "Showing ${results.messages.size} of ${results.matched} matches · " +
                                "Most recently added first",
                        )
                        if (results.limited) {
                            TextBodyLarge("Results are limited. Refine your search to find other messages.")
                        }
                    }
                    items(results.messages, key = { it.id }) { message ->
                        ButtonText(
                            "${message.subject.ifBlank { "(No subject)" }} · ${message.sender}",
                            {
                                keyboard?.focus(false)
                                onEvent(ServerSearchEvent.Read(message.id))
                            },
                            enabled = !state.busy,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerSearchReader(
    content: MailContent,
    accountName: String,
    busy: Boolean,
    modifier: Modifier = Modifier,
) {
    MessageReaderPage(
        MessageReaderPageContent(
            subject = content.summary.subject,
            sender = content.summary.sender,
            body = content.body,
            accountName = accountName,
            complete = content.complete,
            plainText = content.plainText,
            unread = content.summary.unread,
            starred = content.summary.starred,
            busy = busy,
            attachments = content.readerAttachments(),
        ),
        modifier,
    )
}

@Composable
private fun ServerSearchForm(
    state: ServerSearchState,
    onEvent: (ServerSearchEvent) -> Unit,
    keyboard: MaliitKeyboard?,
) {
    val focus = rememberServerSearchFocus(state, onEvent, keyboard)
    TextBodyLarge("Online search sends your query to this folder's mail server.")
    TextFieldOutlined(
        state.input,
        { onEvent(ServerSearchEvent.Text(it)) },
        Modifier.fillMaxWidth().onFocusChanged { focus(it.isFocused) },
        label = "Server search query",
        isSingleLine = true,
        isEnabled = !state.busy,
    )
    ButtonText(
        if (state.fullText) "Search headers and message text" else "Search subject and address headers",
        { onEvent(ServerSearchEvent.FullText) },
        enabled = !state.busy,
    )
    ButtonText(stringResource(Res.string.ut_action_search), {
        keyboard?.focus(false)
        onEvent(ServerSearchEvent.Search)
    }, enabled = !state.busy && state.account != null && state.input.text.isNotBlank())
    TextBodyLarge("Matching follows your server's search rules. Opening a result downloads and caches that message.")
}

@Composable
private fun rememberServerSearchFocus(
    state: ServerSearchState,
    onEvent: (ServerSearchEvent) -> Unit,
    keyboard: MaliitKeyboard?,
): (Boolean) -> Unit {
    var focused by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(state)
    DisposableEffect(keyboard) { onDispose { keyboard?.focus(false) } }
    LaunchedEffect(keyboard) {
        keyboard?.events?.collect { edit ->
            if (focused && keyboard.focused && !latest.busy) onEvent(ServerSearchEvent.Keyboard(edit))
        }
    }
    return { value ->
        focused = value
        keyboard?.focus(value)
    }
}
