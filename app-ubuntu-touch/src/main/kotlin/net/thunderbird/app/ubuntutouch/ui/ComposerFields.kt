package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fsck.k9.message.QuotedTextMode
import kotlinx.collections.immutable.toImmutableList
import net.thunderbird.app.ubuntutouch.ComposeField
import net.thunderbird.app.ubuntutouch.ComposerEvent
import net.thunderbird.app.ubuntutouch.ComposerState
import net.thunderbird.app.ubuntutouch.UtQuoteResources
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_compose_content_hint
import net.thunderbird.app.ubuntutouch.resources.ut_compose_delete_quoted_text
import net.thunderbird.app.ubuntutouch.resources.ut_compose_edit_quoted_text
import net.thunderbird.app.ubuntutouch.resources.ut_compose_show_quoted_text
import net.thunderbird.app.ubuntutouch.resources.ut_compose_subject_hint
import net.thunderbird.app.ubuntutouch.resources.ut_recipient_bcc
import net.thunderbird.app.ubuntutouch.resources.ut_recipient_cc
import net.thunderbird.app.ubuntutouch.resources.ut_recipient_from
import net.thunderbird.app.ubuntutouch.resources.ut_recipient_to
import net.thunderbird.app.ubuntutouch.silentEngineLogger
import net.thunderbird.components.ui.bolt.atom.DividerHorizontal
import net.thunderbird.components.ui.bolt.atom.DropdownMenuBox
import net.thunderbird.components.ui.bolt.atom.button.ButtonIcon
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.icon.Icons
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.atom.text.TextBodyMedium
import net.thunderbird.components.ui.bolt.theme.BoltTheme
import net.thunderbird.feature.mail.message.composer.response.UserInputEmailAddressParser
import net.thunderbird.feature.mail.message.composer.ui.IdentityOption
import net.thunderbird.feature.mail.message.composer.ui.QuotedTextSplit
import net.thunderbird.feature.mail.message.composer.ui.UserInputRecipientTokenizer
import net.thunderbird.feature.mail.message.composer.ui.splitQuotedText
import org.jetbrains.compose.resources.stringResource

/**
 * MessageCompose's header and body, as message_compose.xml lays them out: flat From, To, Cc, Bcc and Subject rows
 * with a divider under each, then the body, then the quoted original in its own panel.
 */
@Composable
internal fun ComposerFields(state: ComposerState, onEvent: (ComposerEvent) -> Unit) {
    val tokenizer = remember { UserInputRecipientTokenizer(UserInputEmailAddressParser(silentEngineLogger)) }
    Column(Modifier.fillMaxWidth()) {
        FromRow(state, onEvent)
        RowDivider()
        RecipientRow(ComposeField.TO, stringResource(Res.string.ut_recipient_to), state, onEvent, tokenizer) {
            if (!(state.ccBcc.cc && state.ccBcc.bcc)) {
                ButtonIcon(
                    onClick = { onEvent(ComposerEvent.ExpandCcBcc) },
                    imageVector = Icons.Outlined.ExpandMore,
                    enabled = !state.busy,
                    contentDescription = CC_BCC,
                )
            }
        }
        RowDivider()
        if (state.ccBcc.cc) {
            RecipientRow(ComposeField.CC, stringResource(Res.string.ut_recipient_cc), state, onEvent, tokenizer)
            RowDivider()
        }
        if (state.ccBcc.bcc) {
            RecipientRow(ComposeField.BCC, stringResource(Res.string.ut_recipient_bcc), state, onEvent, tokenizer)
            RowDivider()
        }
        SubjectRow(state, onEvent)
        RowDivider()
        BodyAndQuote(state, onEvent)
    }
}

@Composable
private fun RowDivider() {
    DividerHorizontal(thickness = 1.dp, color = BoltTheme.colors.outlineVariant)
}

@Composable
internal fun FieldLabel(text: String) {
    TextBodyLarge(text, Modifier.width(LABEL_WIDTH), color = BoltTheme.colors.onSurfaceVariant, maxLines = 1)
}

/** One entry of the From drop-down, and the event that picks it. */
private class FromEntry(val label: String, val event: ComposerEvent)

/**
 * The From row: the chosen identity, and a drop-down of every identity of every account (choosing one may move the
 * draft).
 */
@Composable
private fun FromRow(state: ComposerState, onEvent: (ComposerEvent) -> Unit) {
    val entries = if (state.fromChoices.isNotEmpty()) {
        state.fromChoices.map { FromEntry(it.option.described(), ComposerEvent.FromAccount(it.account, it.index)) }
    } else {
        state.identities.mapIndexed { index, option -> FromEntry(option.described(), ComposerEvent.Identity(index)) }
    }
    val current = state.fromChoices.firstOrNull { it.account == state.account && it.index == state.identity }?.option
        ?: state.identities.getOrNull(state.identity)
    var expanded by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = FROM_ROW_HEIGHT).padding(start = ROW_START, end = ROW_END),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FieldLabel(stringResource(Res.string.ut_recipient_from))
        TextBodyLarge(current?.label.orEmpty(), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (entries.size > 1) {
            DropdownMenuBox(
                expanded = expanded,
                onExpandedChange = { expanded = it },
                options = entries.toImmutableList(),
                onItemSelected = {
                    expanded = false
                    onEvent(it.event)
                },
                enabled = !state.busy,
                optionToString = { it.label },
            ) {
                ButtonIcon(
                    onClick = { expanded = true },
                    imageVector = Icons.Outlined.ExpandMore,
                    enabled = !state.busy,
                    contentDescription = CHOOSE_FROM,
                )
            }
        }
    }
}

private fun IdentityOption.described(): String =
    label + description?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()

@Composable
private fun SubjectRow(state: ComposerState, onEvent: (ComposerEvent) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = ROW_HEIGHT).padding(start = ROW_START, end = ROW_START),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FlatTextField(
            state.fields.getValue(ComposeField.SUBJECT),
            { onEvent(ComposerEvent.Change(ComposeField.SUBJECT, it)) },
            ComposeField.SUBJECT.label,
            Modifier.weight(1f),
            enabled = !state.busy,
            placeholder = stringResource(Res.string.ut_compose_subject_hint),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
    }
}

/**
 * The body holds what the user writes; a reply's or forward's quote sits under it in the quoted-text panel, as
 * Thunderbird's quoted_text area. The draft keeps one body text (reply, then quote), so an edit of either part
 * rebuilds it.
 */
@Composable
private fun BodyAndQuote(state: ComposerState, onEvent: (ComposerEvent) -> Unit) {
    val value = state.fields.getValue(ComposeField.BODY)
    val split = if (state.quoteMode == QuotedTextMode.NONE) null else splitQuotedText(value.text, QUOTE_SEPARATOR)
    val reply = split?.reply?.trimEnd('\n') ?: value.text
    val gap = split?.reply?.substring(reply.length).orEmpty()
    val tail = gap + split?.quote.orEmpty()
    Column(Modifier.fillMaxWidth()) {
        FlatTextField(
            value.clampedTo(reply),
            { onEvent(ComposerEvent.Change(ComposeField.BODY, it.copy(text = it.text + tail))) },
            ComposeField.BODY.label,
            Modifier.fillMaxWidth().heightIn(min = BODY_MIN_HEIGHT).padding(horizontal = ROW_START, vertical = 12.dp),
            enabled = !state.busy,
            singleLine = false,
            placeholder = stringResource(Res.string.ut_compose_content_hint),
        )
        state.signature?.let {
            TextBodyMedium(
                "Signature added when queued:\n$it",
                Modifier.padding(horizontal = ROW_START),
                color = BoltTheme.colors.onSurfaceVariant,
            )
        }
        if (split != null) QuotePanel(state, onEvent, split, value)
    }
}

@Composable
private fun QuotePanel(
    state: ComposerState,
    onEvent: (ComposerEvent) -> Unit,
    split: QuotedTextSplit,
    body: TextFieldValue,
) {
    if (state.quoteMode == QuotedTextMode.HIDE) {
        ButtonText(
            stringResource(Res.string.ut_compose_show_quoted_text),
            { onEvent(ComposerEvent.QuotedText(QuotedTextMode.SHOW)) },
            Modifier.padding(horizontal = 4.dp),
            enabled = !state.busy,
        )
        return
    }
    var quote by remember { mutableStateOf(TextFieldValue(split.quote)) }
    val shown = if (quote.text == split.quote) quote else TextFieldValue(split.quote, TextRange(split.quote.length))
    val accent = BoltTheme.colors.primary
    Row(Modifier.fillMaxWidth().padding(start = ROW_START, end = ROW_END, top = 8.dp, bottom = 8.dp)) {
        Box(
            Modifier.weight(1f).drawBehind {
                drawRect(accent, size = Size(QUOTE_ACCENT.toPx(), size.height))
            }.padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
        ) {
            if (state.quoteHtml) {
                // The original's HTML is sent as it is; Thunderbird shows it read-only until "Edit quoted text".
                TextBodyMedium(split.quote, color = BoltTheme.colors.onSurfaceVariant)
            } else {
                FlatTextField(
                    shown,
                    {
                        quote = it
                        onEvent(ComposerEvent.Change(ComposeField.BODY, body.copy(text = split.reply + it.text)))
                    },
                    QUOTED_TEXT,
                    Modifier.fillMaxWidth(),
                    enabled = !state.busy,
                    singleLine = false,
                )
            }
        }
        Column {
            if (state.quoteHtml) {
                ButtonText(
                    stringResource(Res.string.ut_compose_edit_quoted_text),
                    { onEvent(ComposerEvent.EditQuote) },
                    enabled = !state.busy,
                )
            }
            ButtonIcon(
                onClick = { onEvent(ComposerEvent.QuotedText(QuotedTextMode.HIDE)) },
                imageVector = Icons.Outlined.Close,
                enabled = !state.busy,
                contentDescription = stringResource(Res.string.ut_compose_delete_quoted_text),
            )
        }
    }
}

/** [this] with its text replaced by [text] (a prefix of it), the selection and composing region kept inside. */
private fun TextFieldValue.clampedTo(text: String): TextFieldValue {
    if (text == this.text) return this
    fun clamp(range: TextRange) = TextRange(range.start.coerceAtMost(text.length), range.end.coerceAtMost(text.length))
    return TextFieldValue(text, clamp(selection), composition?.let(::clamp))
}

/** A borderless single field of MessageCompose, labelled [description] for the accessibility tree. */
@Composable
internal fun FlatTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    description: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    placeholder: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.semantics { contentDescription = description },
        enabled = enabled,
        singleLine = singleLine,
        textStyle = BoltTheme.typography.bodyLarge.copy(color = BoltTheme.colors.onSurface),
        cursorBrush = SolidColor(BoltTheme.colors.primary),
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        decorationBox = { inner ->
            Box(contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart) {
                if (value.text.isEmpty() && placeholder != null) {
                    TextBodyLarge(placeholder, color = BoltTheme.colors.onSurfaceVariant, maxLines = 1)
                }
                inner()
            }
        },
    )
}

private val QUOTE_SEPARATOR = UtQuoteResources.messageHeaderSeparator()

// message_compose.xml: 12dp side margins, labels in a fixed column so the values line up, 50dp single-line rows.
internal val ROW_START = 12.dp
internal val ROW_END = 4.dp
private val LABEL_WIDTH = 50.dp
internal val ROW_HEIGHT = 50.dp
private val FROM_ROW_HEIGHT = 56.dp
internal val CHIP_HEIGHT = 32.dp
private val BODY_MIN_HEIGHT = 160.dp
private val QUOTE_ACCENT = 2.dp

// The shared composer module keeps its strings private, so these labels are spelled here.
private const val CC_BCC = "Cc/Bcc"
private const val CHOOSE_FROM = "Choose From"
private const val QUOTED_TEXT = "Quoted text"
