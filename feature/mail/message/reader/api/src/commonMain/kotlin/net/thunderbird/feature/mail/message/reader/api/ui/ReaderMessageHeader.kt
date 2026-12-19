package net.thunderbird.feature.mail.message.reader.api.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.image.RemoteImage
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.atom.text.TextBodySmall
import net.thunderbird.components.ui.bolt.atom.text.TextTitleLarge
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderCryptoStatus
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderCryptoTone
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderHeaderState
import org.jetbrains.compose.resources.stringResource
import tfa.feature.mail.message.reader.api.generated.resources.Res
import tfa.feature.mail.message.reader.api.generated.resources.reader_hide_details
import tfa.feature.mail.message.reader.api.generated.resources.reader_show_details
import tfa.feature.mail.message.reader.api.generated.resources.reader_to_label

@Suppress("MagicNumber")
private val AVATAR_COLORS = listOf(
    Color(0xFF5C6BC0),
    Color(0xFF26A69A),
    Color(0xFF8D6E63),
    Color(0xFFAB47BC),
    Color(0xFF42A5F5),
    Color(0xFFEF6C00),
)

/**
 * Thunderbird's message header as one shared Compose layout: avatar letter, sender name and address, date, star,
 * the crypto chip, the collapsed "To:" line, and "Show details" for the full recipient list. The decisions come
 * from [ReaderHeaderState]; the host keeps the state and flips [ReaderHeaderState.toggled] in [onToggle].
 */
@Composable
fun ReaderMessageHeader(
    header: ReaderHeaderState,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            ReaderAvatar(header.avatarLetter, header.senderName, header.avatarUrl)
            Column(Modifier.weight(1f)) {
                TextTitleLarge(header.senderName)
                if (header.showSenderAddress) TextBodySmall(header.senderAddress.orEmpty())
            }
            if (header.starred) TextBodyLarge("★")
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            header.date?.takeIf { it.isNotBlank() }?.let { TextBodySmall(it) }
            if (header.showCryptoChip) ReaderCryptoChip(header.cryptoStatus)
        }
        if (header.expanded && header.recipientGroups.isNotEmpty()) {
            header.recipientGroups.forEach { group ->
                TextBodyLarge("${group.kind}: ${group.names.joinToString(", ")}")
            }
        } else {
            val toLabel = stringResource(Res.string.reader_to_label)
            header.recipientSummary?.takeIf { it.isNotBlank() }?.let { TextBodyLarge("$toLabel $it") }
        }
        if (header.canExpand) {
            val toggleLabel = if (header.expanded) Res.string.reader_hide_details else Res.string.reader_show_details
            ButtonText(stringResource(toggleLabel), onToggle)
        }
    }
}

@Composable
private fun ReaderAvatar(letter: String, seed: String, photoUrl: String?) {
    val color = AVATAR_COLORS[(seed.hashCode() and Int.MAX_VALUE) % AVATAR_COLORS.size]
    Box(Modifier.size(40.dp).clip(CircleShape).background(color), Alignment.Center) {
        val initial: @Composable BoxScope.() -> Unit = { TextBodyLarge(letter, color = Color.White) }
        if (photoUrl == null) {
            initial()
        } else {
            // The initial shows while the picture loads and stays if it cannot be opened.
            RemoteImage(photoUrl, Modifier.size(40.dp), placeholder = initial)
        }
    }
}

@Composable
private fun ReaderCryptoChip(status: ReaderCryptoStatus) {
    val color = when (status.tone) {
        ReaderCryptoTone.Green -> Color(0xFF2E7D32)
        ReaderCryptoTone.Blue -> Color(0xFF1565C0)
        ReaderCryptoTone.Orange -> Color(0xFFEF6C00)
        ReaderCryptoTone.Red -> Color(0xFFC62828)
        ReaderCryptoTone.Black -> Color(0xFF212121)
        ReaderCryptoTone.Grey -> Color(0xFF757575)
    }
    Box(Modifier.clip(RoundedCornerShape(12.dp)).background(color).padding(horizontal = 8.dp, vertical = 2.dp)) {
        TextBodySmall(status.chipText, color = Color.White)
    }
}
