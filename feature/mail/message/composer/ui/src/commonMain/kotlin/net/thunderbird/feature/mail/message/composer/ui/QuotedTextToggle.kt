@file:Suppress("UnstableCollections", "ModifierMissing")

package net.thunderbird.feature.mail.message.composer.ui

import androidx.compose.runtime.Composable
import com.fsck.k9.message.QuotedTextMode
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.feature.mail.message.composer.ui.resources.Res
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_quoted_text_hide
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_quoted_text_show
import org.jetbrains.compose.resources.stringResource

/** Show or hide the quoted original of a reply, like Thunderbird's quoted message view. Nothing without a quote. */
@Composable
public fun QuotedTextToggle(
    mode: QuotedTextMode,
    onModeChange: (QuotedTextMode) -> Unit,
    enabled: Boolean = true,
    showLabel: String = stringResource(Res.string.composer_quoted_text_show),
    hideLabel: String = stringResource(Res.string.composer_quoted_text_hide),
) {
    if (mode == QuotedTextMode.NONE) return
    ButtonText(
        if (mode == QuotedTextMode.SHOW) hideLabel else showLabel,
        { onModeChange(mode.toggled()) },
        enabled = enabled,
    )
}
