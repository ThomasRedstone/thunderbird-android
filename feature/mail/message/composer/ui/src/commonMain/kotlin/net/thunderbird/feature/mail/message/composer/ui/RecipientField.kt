@file:Suppress("UnstableCollections", "MatchingDeclarationName")

package net.thunderbird.feature.mail.message.composer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.textfield.TextFieldOutlined
import net.thunderbird.feature.mail.message.composer.ui.resources.Res
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_recipient_invalid
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_remove
import org.jetbrains.compose.resources.stringResource

/**
 * A recipient field's text divided into the entries already completed (each ends at a `,`, `;` or line break outside
 * quotes and angle brackets) and the entry still being typed.
 */
public data class RecipientTextSplit(val committed: String, val pending: String)

public fun splitRecipientText(text: String): RecipientTextSplit {
    var inQuote = false
    var angle = false
    var lastSeparator = -1
    var index = 0
    while (index < text.length) {
        when (text[index]) {
            '\\' -> if (inQuote) index++
            '"' -> if (!angle) inQuote = !inQuote
            '<', '>' -> if (!inQuote) angle = text[index] == '<'
            ',', ';', '\n' -> if (!inQuote && !angle) lastSeparator = index
            else -> Unit
        }
        index++
    }
    var end = lastSeparator + 1
    while (end < text.length && text[end] == ' ') end++
    return RecipientTextSplit(text.substring(0, end), text.substring(end))
}

/**
 * The pending part of [value] as its own field value, with the selection and the keyboard's composing region moved
 * to match. Keeping the composing region lets the next preedit replace the last one instead of adding to it.
 */
public fun pendingValue(value: TextFieldValue): TextFieldValue {
    val split = splitRecipientText(value.text)
    val offset = split.committed.length
    return value.copy(
        text = split.pending,
        selection = TextRange(
            (value.selection.start - offset).coerceIn(0, split.pending.length),
            (value.selection.end - offset).coerceIn(0, split.pending.length),
        ),
        composition = value.composition
            ?.takeIf { it.min >= offset }
            ?.let { TextRange(it.start - offset, it.end - offset) },
    )
}

/** The whole field value after the pending part was edited to [edited]. */
public fun withEditedPending(value: TextFieldValue, edited: TextFieldValue): TextFieldValue {
    val offset = splitRecipientText(value.text).committed.length
    val committed = value.text.substring(0, offset)
    return edited.copy(
        text = committed + edited.text,
        selection = TextRange(edited.selection.start + offset, edited.selection.end + offset),
        composition = edited.composition?.let { TextRange(it.start + offset, it.end + offset) },
    )
}

/** The entries before the one being typed, as chips. */
public fun committedChips(text: String, tokenizer: RecipientTokenizer): List<RecipientChip> =
    tokenizer.tokenize(splitRecipientText(text).committed)

/**
 * Thunderbird's recipient field: the completed recipients are chips in the same wrapping row as the text input
 * for the next one. The [value] is still the whole field text, so a caller that routes keyboard edits to the
 * whole value keeps working; only the pending part is shown in the input. Tapping a chip removes it. [modifier]
 * goes on the whole row, so a focus observer on it sees the input gain and lose focus.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
public fun RecipientField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    tokenizer: RecipientTokenizer,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    removeLabel: String = stringResource(Res.string.composer_remove),
    invalidLabel: String = stringResource(Res.string.composer_recipient_invalid),
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val chips = committedChips(value.text, tokenizer)
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        chips.forEachIndexed { index, chip ->
            val suffix = if (chip.valid) "" else " ($invalidLabel)"
            ButtonText("${chip.display}$suffix · $removeLabel", {
                onValueChange(TextFieldValue(removeCommittedChip(value.text, chips, index)))
            }, enabled = enabled)
        }
        TextFieldOutlined(
            pendingValue(value),
            { onValueChange(withEditedPending(value, it)) },
            Modifier.widthIn(min = 200.dp).weight(1f),
            label = label,
            isSingleLine = true,
            isEnabled = enabled,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
        )
    }
}

/** The field text without the completed chip at [index]; what is being typed stays. */
public fun removeCommittedChip(text: String, chips: List<RecipientChip>, index: Int): String {
    val remaining = removeChip(chips, index)
    val pending = splitRecipientText(text).pending
    return if (remaining.isEmpty()) pending else "$remaining, $pending"
}
