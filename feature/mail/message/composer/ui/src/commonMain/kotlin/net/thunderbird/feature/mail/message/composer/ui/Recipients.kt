@file:Suppress("UnstableCollections", "ModifierMissing")

package net.thunderbird.feature.mail.message.composer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.feature.mail.message.composer.ui.resources.Res
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_cc_bcc
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_recipient_invalid
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_remove
import org.jetbrains.compose.resources.stringResource

/** One recipient token of a To/Cc/Bcc field. [valid] is false for text that is not a usable address. */
public data class RecipientChip(val display: String, val address: String, val valid: Boolean)

/** Turns the text of a recipient field into chips; the JVM implementation uses `UserInputEmailAddressParser`. */
public fun interface RecipientTokenizer {
    public fun tokenize(text: String): List<RecipientChip>
}

/**
 * Which of the Cc and Bcc rows are shown, as Thunderbird's `RecipientPresenter`: a row appears when it has content
 * (a reply with Cc, a draft) or when the user expands them, and stays once shown.
 */
public data class CcBccVisibility(val cc: Boolean = false, val bcc: Boolean = false) {
    public val any: Boolean get() = cc || bcc

    /** The "show Cc/Bcc" expander: both rows appear. */
    public fun expanded(): CcBccVisibility = CcBccVisibility(cc = true, bcc = true)

    /** Keeps the rows already shown and adds those whose text is not blank. */
    public fun reconciled(ccText: String, bccText: String): CcBccVisibility =
        CcBccVisibility(cc || ccText.isNotBlank(), bcc || bccText.isNotBlank())
}

/** The text of the field without the chip at [index]. */
public fun removeChip(chips: List<RecipientChip>, index: Int): String =
    chips.filterIndexed { i, _ -> i != index }.joinToString(", ") { it.display }

/** Whether every non-blank field has at least one chip and no invalid ones. */
public fun recipientsAreValid(to: List<RecipientChip>, cc: List<RecipientChip>, bcc: List<RecipientChip>): Boolean =
    to.isNotEmpty() && (to + cc + bcc).all { it.valid }

/**
 * Chips of a recipient field. Tapping a chip removes it (the caller rewrites the field text); invalid chips are
 * marked so the user sees what the message cannot be sent to.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
public fun RecipientChips(
    chips: List<RecipientChip>,
    onRemove: (Int) -> Unit,
    enabled: Boolean = true,
    removeLabel: String = stringResource(Res.string.composer_remove),
    invalidLabel: String = stringResource(Res.string.composer_recipient_invalid),
) {
    if (chips.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            chips.forEachIndexed { index, chip ->
                val suffix = if (chip.valid) "" else " ($invalidLabel)"
                ButtonText("${chip.display}$suffix · $removeLabel", { onRemove(index) }, enabled = enabled)
            }
        }
    }
}

/** The "Cc/Bcc" expander row of the compose screen. */
@Composable
public fun CcBccExpander(
    visibility: CcBccVisibility,
    onExpand: () -> Unit,
    enabled: Boolean = true,
    label: String = stringResource(Res.string.composer_cc_bcc),
) {
    if (!(visibility.cc && visibility.bcc)) ButtonText(label, onExpand, enabled = enabled)
}
