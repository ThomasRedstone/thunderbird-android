@file:Suppress("UnstableCollections", "ModifierMissing", "MatchingDeclarationName")

package net.thunderbird.feature.mail.message.composer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.feature.mail.message.composer.ui.resources.Res
import net.thunderbird.feature.mail.message.composer.ui.resources.composer_attachment_remove
import org.jetbrains.compose.resources.stringResource

/** One attachment in the composer, as the strip shows it: the name, the formatted size and a way to remove it. */
public data class ComposeAttachmentItem(val id: String, val name: String, val size: Long) {
    override fun toString(): String = "ComposeAttachmentItem(id=$id, size=$size)"
}

/**
 * The composer's attachment chips, like Thunderbird's compose attachment list: file name, size, remove. With a
 * [limitBytes] it also warns once the attachments use most of it. Thunderbird itself sets no limit in the composer;
 * a platform with a hard cap passes it so the user sees it coming.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
public fun AttachmentStrip(
    attachments: List<ComposeAttachmentItem>,
    onRemove: ((String) -> Unit)?,
    enabled: Boolean = true,
    limitBytes: Long? = null,
    removeLabel: ((String) -> String)? = null,
) {
    if (attachments.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            attachments.forEach { item ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextBodyLarge("${item.name} (${formatAttachmentSize(item.size)})")
                    if (onRemove != null) {
                        ButtonText(
                            removeLabel?.invoke(item.name)
                                ?: stringResource(Res.string.composer_attachment_remove, item.name),
                            { onRemove(item.id) },
                            enabled = enabled,
                        )
                    }
                }
            }
        }
        limitBytes?.let { attachmentLimitWarning(attachments.sumOf { it.size }, it) }?.let { TextBodyLarge(it) }
    }
}

/** A short size text: bytes below 1 KB, then KB or MB with one decimal (binary units, as the reader shows them). */
public fun formatAttachmentSize(bytes: Long): String = when {
    bytes < KILOBYTE -> "$bytes B"
    bytes < MEGABYTE -> "${tenths(bytes, KILOBYTE)} KB"
    else -> "${tenths(bytes, MEGABYTE)} MB"
}

/** A warning once [total] reaches 80% of [limit], saying how much is used; null while there is plenty of room. */
public fun attachmentLimitWarning(total: Long, limit: Long): String? = when {
    limit <= 0 -> null

    total > limit -> "Attachments are over the ${formatAttachmentSize(limit)} limit."

    total * WARN_DENOMINATOR >= limit * WARN_NUMERATOR ->
        "Attachments use ${formatAttachmentSize(total)} of the ${formatAttachmentSize(limit)} limit."

    else -> null
}

private fun tenths(bytes: Long, unit: Long): String {
    val value = bytes * DECIMAL / unit
    return "${value / DECIMAL}.${value % DECIMAL}"
}

private const val DECIMAL = 10L
private const val KILOBYTE = 1024L
private const val MEGABYTE = 1024L * 1024
private const val WARN_NUMERATOR = 4L
private const val WARN_DENOMINATOR = 5L
