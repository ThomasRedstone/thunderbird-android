package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import net.thunderbird.app.ubuntutouch.MailContent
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
) {
    Column(
        Modifier.fillMaxSize().padding(16.dp),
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
                        ServerSearchForm(state, onEvent)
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
) {
    val focusManager = LocalFocusManager.current
    TextBodyLarge("Online search sends your query to this folder's mail server.")
    TextFieldOutlined(
        state.input,
        { onEvent(ServerSearchEvent.Text(it)) },
        Modifier.fillMaxWidth(),
        label = "Server search query",
        isSingleLine = true,
        isEnabled = !state.busy,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onEvent(ServerSearchEvent.Search) }),
    )
    ButtonText(
        if (state.fullText) "Search headers and message text" else "Search subject and address headers",
        { onEvent(ServerSearchEvent.FullText) },
        enabled = !state.busy,
    )
    ButtonText(stringResource(Res.string.ut_action_search), {
        focusManager.clearFocus()
        onEvent(ServerSearchEvent.Search)
    }, enabled = !state.busy && state.account != null && state.input.text.isNotBlank())
    TextBodyLarge("Matching follows your server's search rules. Opening a result downloads and caches that message.")
}
