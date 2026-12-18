package net.thunderbird.feature.mail.message.reader.api.ui.component.organism

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import net.thunderbird.feature.mail.message.reader.api.R
import net.thunderbird.feature.mail.message.reader.api.ui.attachment.AttachmentUiItem

/** Android's attachment card: the shared [AttachmentCardContent] with the localized Android string resources. */
@Composable
fun <TPart> AttachmentCard(
    attachment: AttachmentUiItem<TPart>,
    onClick: () -> Unit,
    onDownloadClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AttachmentCardContent(
        attachment = attachment,
        onClick = onClick,
        onDownloadClick = onDownloadClick,
        modifier = modifier,
        unnamedTitle = stringResource(R.string.unnamed_attachment_title),
        encryptedTitle = stringResource(R.string.encrypted_attachment_title),
    )
}
