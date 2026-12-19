@file:Suppress("UnstableCollections", "ModifierMissing")

package net.thunderbird.feature.mail.message.composer.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.feature.mail.message.composer.ui.resources.Res
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_from
import org.jetbrains.compose.resources.stringResource

/** One entry of the "From" list: an identity of the account (name, address and optional description). */
public data class IdentityOption(val name: String?, val email: String, val description: String? = null) {
    /** `Name <address>`, or just the address when the identity has no name, as Thunderbird's `IdentityAdapter`. */
    public val label: String
        get() = name?.takeIf { it.isNotBlank() }?.let { "$it <$email>" } ?: email
}

/** The index of the identity with [email] (case-insensitive), or the default (0) when none matches. */
public fun List<IdentityOption>.indexOfAddress(email: String?): Int =
    indexOfFirst { it.email.equals(email, ignoreCase = true) }.takeIf { it >= 0 } ?: 0

/** The "From" row: shows the selected identity and, when there are several, lets the user pick another. */
@Composable
public fun IdentityPicker(
    identities: List<IdentityOption>,
    selected: Int,
    onSelect: (Int) -> Unit,
    enabled: Boolean = true,
    fromLabel: String = stringResource(Res.string.composer_from),
) {
    val current = identities.getOrNull(selected) ?: return
    var open by remember { mutableStateOf(false) }
    if (identities.size == 1) {
        TextBodyLarge("$fromLabel: ${current.label}")
        return
    }
    ButtonText("$fromLabel: ${current.label}", { open = !open }, enabled = enabled)
    if (open) {
        identities.forEachIndexed { index, option ->
            ButtonText(
                option.label + option.description?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty(),
                {
                    open = false
                    onSelect(index)
                },
                enabled = enabled && index != selected,
            )
        }
    }
}
