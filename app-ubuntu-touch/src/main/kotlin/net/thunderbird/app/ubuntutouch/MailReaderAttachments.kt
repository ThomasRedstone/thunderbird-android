package net.thunderbird.app.ubuntutouch

import net.thunderbird.feature.mail.message.reader.api.domain.formatReaderSize
import net.thunderbird.feature.mail.message.reader.api.domain.mapper.AttachmentViewInfoMapper
import net.thunderbird.feature.mail.message.reader.api.domain.mapper.UNKNOWN_ATTACHMENT_SIZE
import net.thunderbird.feature.mail.message.reader.api.domain.mapper.toAttachmentUiItem
import net.thunderbird.feature.mail.message.reader.api.ui.attachment.AttachmentUiItem

/** Adapts a cached attachment to Thunderbird's attachment metadata so the shared mapper picks the UI item kind. */
private class UtAttachmentMetadata(index: Int, private val info: MailAttachmentInfo) :
    AttachmentViewInfoMapper.AttachmentMetadata<Nothing> {
    override val uri = "ut-attachment:$index"
    override val filename: String = info.displayName
    override val isSupportedImage = false
    override val isContentAvailable = true
    override fun getSize(): Long = if (info.size >= 0) info.size else UNKNOWN_ATTACHMENT_SIZE
    override fun isInlineAttachment() = false
    override fun getMimeType(): String = info.mimeType
    override fun getPart(): Nothing? = null
}

internal fun MailContent.readerAttachments(): List<AttachmentUiItem<*>> = attachments.mapIndexed { index, info ->
    UtAttachmentMetadata(index, info).toAttachmentUiItem(encrypted = false, sizeFormatter = ::formatReaderSize)
}
