@file:Suppress("ModifierMissing")

package net.thunderbird.feature.mail.message.composer.ui

import androidx.compose.runtime.Composable
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.feature.mail.message.composer.ui.resources.Res
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_empty_subject
import org.jetbrains.compose.resources.stringResource

/** Thunderbird's `empty_subject` warning, shown once when a message with no subject is about to be sent. */
@Composable
public fun EmptySubjectNotice() {
    TextBodyLarge(stringResource(Res.string.composer_empty_subject))
}
