package net.thunderbird.feature.mail.message.reader.api.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import net.thunderbird.components.ui.bolt.atom.DropdownMenuBox
import net.thunderbird.components.ui.bolt.atom.button.ButtonIcon
import net.thunderbird.components.ui.bolt.atom.icon.Icons
import net.thunderbird.components.ui.bolt.atom.image.RemoteImage
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.atom.text.TextBodyMedium
import net.thunderbird.components.ui.bolt.atom.text.TextBodySmall
import net.thunderbird.components.ui.bolt.atom.text.TextDisplaySmall
import net.thunderbird.components.ui.bolt.theme.BoltTheme
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderCryptoStatus
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderCryptoTone
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderHeaderState
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderSenderActions
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderSenderMenuEntry
import net.thunderbird.feature.mail.message.reader.api.domain.ReplyAction
import org.jetbrains.compose.resources.stringResource
import tfa.feature.mail.message.reader.api.generated.resources.Res
import tfa.feature.mail.message.reader.api.generated.resources.reader_action_forward
import tfa.feature.mail.message.reader.api.generated.resources.reader_action_reply
import tfa.feature.mail.message.reader.api.generated.resources.reader_action_reply_all
import tfa.feature.mail.message.reader.api.generated.resources.reader_hide_details
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_edit_as_new
import tfa.feature.mail.message.reader.api.generated.resources.reader_menu_message_actions
import tfa.feature.mail.message.reader.api.generated.resources.reader_recipients_format
import tfa.feature.mail.message.reader.api.generated.resources.reader_show_details

@Suppress("MagicNumber")
private val AVATAR_COLORS = listOf(
    Color(0xFF5C6BC0),
    Color(0xFF26A69A),
    Color(0xFF8D6E63),
    Color(0xFFAB47BC),
    Color(0xFF42A5F5),
    Color(0xFFEF6C00),
)

/** Thunderbird's `message_view_header.xml` sizes. */
private val AVATAR_SIZE = 48.dp
private val HEADER_MARGIN = 16.dp

/**
 * Thunderbird's `MessageHeader` participants row as one shared Compose layout: a 48 dp avatar, the sender name with
 * the date beside it, "to …" under the name, then the reply icon and the ⋮ that opens the `single_message_options`
 * popup. A tap on the row shows the details (the sender's address and every recipient), as
 * Thunderbird's tap opens its message details. The decisions come from [ReaderHeaderState] and [ReaderSenderActions];
 * the host keeps the state and flips [ReaderHeaderState.toggled] in [onToggle].
 */
@Composable
fun ReaderMessageHeader(
    header: ReaderHeaderState,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    senderActions: ReaderSenderActions = ReaderSenderActions(),
    onSenderAction: (ReaderSenderMenuEntry) -> Unit = {},
) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            val toggleLabel = stringResource(
                if (header.expanded) Res.string.reader_hide_details else Res.string.reader_show_details,
            )
            Row(
                Modifier.weight(1f).clickable(
                    enabled = header.canExpand,
                    onClickLabel = toggleLabel,
                    role = Role.Button,
                    onClick = onToggle,
                ),
            ) {
                ReaderAvatar(header.avatarLetter, header.senderName, header.avatarUrl, Modifier.padding(HEADER_MARGIN))
                ReaderParticipants(header, Modifier.weight(1f).padding(top = HEADER_MARGIN, bottom = HEADER_MARGIN))
            }
            ReaderSenderButtons(senderActions, onSenderAction, Modifier.padding(top = HEADER_MARGIN))
        }
        if (header.expanded) ReaderHeaderDetailLines(header)
    }
}

@Composable
private fun ReaderParticipants(header: ReaderHeaderState, modifier: Modifier = Modifier) {
    Column(modifier) {
        Row {
            // The name takes what the date leaves; the date sits on the name's baseline right after it.
            TextBodyLarge(
                header.senderName,
                Modifier.weight(1f, fill = false).alignByBaseline(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            header.date?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.width(8.dp))
                TextBodySmall(
                    it,
                    Modifier.alignByBaseline().padding(end = 4.dp),
                    color = BoltTheme.colors.secondary,
                    maxLines = 1,
                )
            }
        }
        header.recipientSummary?.takeIf { it.isNotBlank() }?.let {
            TextBodyMedium(
                stringResource(Res.string.reader_recipients_format, it),
                color = BoltTheme.colors.secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (header.showCryptoChip) ReaderCryptoChip(header.cryptoStatus, Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun ReaderSenderButtons(
    actions: ReaderSenderActions,
    onAction: (ReaderSenderMenuEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.padding(end = 4.dp)) {
        when (actions.primary) {
            ReplyAction.REPLY -> ButtonIcon(
                onClick = { onAction(ReaderSenderMenuEntry.REPLY) },
                imageVector = Icons.Outlined.Reply,
                contentDescription = stringResource(Res.string.reader_action_reply),
            )

            ReplyAction.REPLY_ALL -> ButtonIcon(
                onClick = { onAction(ReaderSenderMenuEntry.REPLY_ALL) },
                imageVector = Icons.Outlined.ReplyAll,
                contentDescription = stringResource(Res.string.reader_action_reply_all),
            )

            null -> Unit
        }
        if (actions.popup.isNotEmpty()) ReaderSenderMenu(actions.popup.toImmutableList(), onAction)
    }
}

@Composable
private fun ReaderSenderMenu(
    entries: ImmutableList<ReaderSenderMenuEntry>,
    onAction: (ReaderSenderMenuEntry) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val labels = ReaderSenderMenuEntry.entries.associateWith { stringResource(it.label) }
    DropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        options = entries,
        onItemSelected = {
            expanded = false
            onAction(it)
        },
        optionToString = { labels.getValue(it) },
    ) {
        ButtonIcon(
            onClick = { expanded = true },
            imageVector = Icons.Outlined.MoreVert,
            contentDescription = stringResource(Res.string.reader_menu_message_actions),
        )
    }
}

private val ReaderSenderMenuEntry.label
    get() = when (this) {
        ReaderSenderMenuEntry.REPLY -> Res.string.reader_action_reply
        ReaderSenderMenuEntry.REPLY_ALL -> Res.string.reader_action_reply_all
        ReaderSenderMenuEntry.FORWARD -> Res.string.reader_action_forward
        ReaderSenderMenuEntry.EDIT_AS_NEW -> Res.string.reader_menu_edit_as_new
    }

/** The details a tap on the sender row shows: the address and every recipient by header. */
@Composable
private fun ReaderHeaderDetailLines(header: ReaderHeaderState) {
    Column(
        Modifier.fillMaxWidth().padding(start = HEADER_MARGIN, end = HEADER_MARGIN, bottom = HEADER_MARGIN),
        Arrangement.spacedBy(4.dp),
    ) {
        if (header.showSenderAddress) TextBodyMedium(header.senderAddress.orEmpty())
        header.recipientGroups.forEach { group ->
            TextBodyMedium("${group.kind}: ${group.names.joinToString(", ")}")
        }
    }
}

@Composable
private fun ReaderAvatar(letter: String, seed: String, photoUrl: String?, modifier: Modifier = Modifier) {
    val color = AVATAR_COLORS[(seed.hashCode() and Int.MAX_VALUE) % AVATAR_COLORS.size]
    Box(modifier.size(AVATAR_SIZE).clip(CircleShape).background(color), Alignment.Center) {
        val initial: @Composable BoxScope.() -> Unit = { TextDisplaySmall(letter, color = Color.White) }
        if (photoUrl == null) {
            initial()
        } else {
            // The initial shows while the picture loads and stays if it cannot be opened.
            RemoteImage(photoUrl, Modifier.size(AVATAR_SIZE), placeholder = initial)
        }
    }
}

@Composable
private fun ReaderCryptoChip(status: ReaderCryptoStatus, modifier: Modifier = Modifier) {
    val color = when (status.tone) {
        ReaderCryptoTone.Green -> Color(0xFF2E7D32)
        ReaderCryptoTone.Blue -> Color(0xFF1565C0)
        ReaderCryptoTone.Orange -> Color(0xFFEF6C00)
        ReaderCryptoTone.Red -> Color(0xFFC62828)
        ReaderCryptoTone.Black -> Color(0xFF212121)
        ReaderCryptoTone.Grey -> Color(0xFF757575)
    }
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(color).padding(horizontal = 8.dp, vertical = 2.dp)) {
        TextBodySmall(status.chipText, color = Color.White)
    }
}
