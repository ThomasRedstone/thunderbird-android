package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.thunderbird.app.ubuntutouch.ComposeField
import net.thunderbird.app.ubuntutouch.ComposerEvent
import net.thunderbird.app.ubuntutouch.ComposerState
import net.thunderbird.app.ubuntutouch.MaliitTextEdit
import net.thunderbird.components.ui.bolt.atom.ClickableSurface
import net.thunderbird.components.ui.bolt.atom.text.TextBodyMedium
import net.thunderbird.components.ui.bolt.theme.BoltTheme
import net.thunderbird.feature.mail.message.composer.ui.RecipientChip
import net.thunderbird.feature.mail.message.composer.ui.RecipientTokenizer
import net.thunderbird.feature.mail.message.composer.ui.committedChips
import net.thunderbird.feature.mail.message.composer.ui.pendingValue
import net.thunderbird.feature.mail.message.composer.ui.removeCommittedChip
import net.thunderbird.feature.mail.message.composer.ui.splitRecipientText
import net.thunderbird.feature.mail.message.composer.ui.withEditedPending
import net.thunderbird.feature.mail.message.list.ui.component.molecule.MessageItemAvatarCircle
import net.thunderbird.feature.mail.message.list.ui.component.molecule.MessageItemAvatarCircleDefaults
import net.thunderbird.feature.mail.message.list.ui.state.Avatar
import net.thunderbird.feature.mail.message.reader.api.domain.contactLetter

/**
 * A recipient row: the label, the finished recipients as chips with their avatar, and the input for the next one in
 * the same wrapping line (RecipientSelectView). The field value is still the whole text, so keyboard edits that act
 * on the whole value keep working; only the pending part is in the input. Tapping a chip removes it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecipientRow(
    field: ComposeField,
    label: String,
    state: ComposerState,
    onEvent: (ComposerEvent) -> Unit,
    tokenizer: RecipientTokenizer,
    trailing: @Composable () -> Unit = {},
) {
    val value = state.fields.getValue(field)
    val chips = committedChips(value.text, tokenizer)
    val focusManager = LocalFocusManager.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = ROW_HEIGHT).padding(start = ROW_START, end = ROW_END),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FieldLabel(label)
        FlowRow(
            Modifier.weight(1f).padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            chips.forEachIndexed { index, chip ->
                RecipientChipView(chip, !state.busy) {
                    onEvent(ComposerEvent.Change(field, TextFieldValue(removeCommittedChip(value.text, chips, index))))
                }
            }
            FlatTextField(
                pendingValue(value),
                { onEvent(ComposerEvent.Change(field, withEditedPending(value, it))) },
                field.label,
                Modifier.widthIn(min = 80.dp).weight(1f).heightIn(min = CHIP_HEIGHT),
                enabled = !state.busy,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { recipientEnter(field, value, onEvent, focusManager) }),
            )
        }
        trailing()
    }
    RecipientSuggestions(value, !state.busy) { onEvent(ComposerEvent.Change(field, it)) }
}

/** A recipient chip: the contact's avatar and name on a pill, as Thunderbird's recipient token. */
@Composable
private fun RecipientChipView(chip: RecipientChip, enabled: Boolean, onRemove: () -> Unit) {
    val description = chip.display + (if (chip.valid) "" else " ($INVALID)") + " · $REMOVE"
    val remove = { if (enabled) onRemove() }
    ClickableSurface(
        onClick = remove,
        modifier = Modifier.height(CHIP_HEIGHT).semantics {
            role = Role.Button
            contentDescription = description
        },
        shape = CircleShape,
        color = BoltTheme.colors.surfaceContainerHighest,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(CHIP_HEIGHT), contentAlignment = Alignment.Center) {
                MessageItemAvatarCircle(
                    avatar = Avatar.Monogram(contactLetter(chip.display.takeIf { it != chip.address }, chip.address)),
                    colors = MessageItemAvatarCircleDefaults.colorsFrom(
                        if (chip.valid) BoltTheme.colors.primary else BoltTheme.colors.error,
                    ),
                    onClick = remove,
                    // The shared circle is the list's 48dp slot with 4dp padding; 40dp leaves the chip's 32dp circle.
                    modifier = Modifier.requiredSize(CHIP_HEIGHT + 8.dp),
                )
            }
            TextBodyMedium(
                chip.display,
                Modifier.padding(start = 8.dp, end = 12.dp),
                color = if (chip.valid) BoltTheme.colors.onSurface else BoltTheme.colors.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Enter in a recipient field: an address being typed becomes a recipient; with nothing pending it ends the editing.
 */
private fun recipientEnter(
    field: ComposeField,
    value: TextFieldValue,
    onEvent: (ComposerEvent) -> Unit,
    focusManager: FocusManager,
) {
    if (splitRecipientText(value.text).pending.isNotBlank()) {
        onEvent(ComposerEvent.Keyboard(field, MaliitTextEdit.Commit(", ")))
    } else {
        focusManager.clearFocus()
    }
}

private const val REMOVE = "Remove"
private const val INVALID = "invalid"
