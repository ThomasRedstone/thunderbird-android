package net.thunderbird.feature.mail.message.reader.api.domain.mapper

import net.thunderbird.feature.mail.message.reader.api.ui.attachment.AttachmentUiItem
import net.thunderbird.feature.mail.message.reader.api.ui.attachment.AttachmentUri

const val UNKNOWN_ATTACHMENT_SIZE: Long = -1

/**
 * Choose the [AttachmentUiItem] kind for an attachment, moved from the Android `DefaultAttachmentViewInfoMapper`.
 * [sizeFormatter] is the platform's localized size text; an unknown size is shown as empty text.
 */
fun <TPart> AttachmentViewInfoMapper.AttachmentMetadata<TPart>.toAttachmentUiItem(
    encrypted: Boolean,
    sizeFormatter: (Long) -> String,
): AttachmentUiItem<TPart> {
    val size = getSize()
    val formattedSize = if (size == UNKNOWN_ATTACHMENT_SIZE) "" else sizeFormatter(size)
    val id = AttachmentUri(uri)
    return when {
        isSupportedImage && isContentAvailable -> AttachmentUiItem.RemoteImage(
            id, uri, filename, formattedSize, size, getMimeType(), getPart(), isContentAvailable, encrypted,
        )

        isSupportedImage && isInlineAttachment() -> AttachmentUiItem.InlinedImage(
            id, uri, filename, formattedSize, size, getMimeType(), getPart(), isContentAvailable, encrypted,
        )

        isInlineAttachment() -> AttachmentUiItem.InlinedFile(
            id,
            filename,
            formattedSize,
            size,
            getMimeType(),
            getPart(),
            isContentAvailable,
            encrypted,
        )

        else -> AttachmentUiItem.File(
            id,
            filename,
            formattedSize,
            size,
            getMimeType(),
            getPart(),
            isContentAvailable,
            encrypted,
        )
    }
}
