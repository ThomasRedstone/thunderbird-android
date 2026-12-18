@file:Suppress("UnstableCollections", "ModifierMissing")

package net.thunderbird.feature.mail.message.composer.ui

import androidx.compose.runtime.Composable
import com.fsck.k9.message.QuotedTextMode
import net.thunderbird.components.ui.bolt.atom.button.ButtonText

/** Show or hide the quoted original of a reply, like Thunderbird's quoted message view. Nothing without a quote. */
@Composable
public fun QuotedTextToggle(
    mode: QuotedTextMode,
    onModeChange: (QuotedTextMode) -> Unit,
    enabled: Boolean = true,
    showLabel: String = "Show quoted text",
    hideLabel: String = "Hide quoted text",
) {
    if (mode == QuotedTextMode.NONE) return
    ButtonText(
        if (mode == QuotedTextMode.SHOW) hideLabel else showLabel,
        { onModeChange(mode.toggled()) },
        enabled = enabled,
    )
}
