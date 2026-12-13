package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.Part
import net.thunderbird.feature.mail.message.reader.api.domain.formatReaderSize
import net.thunderbird.feature.mail.message.reader.api.domain.mapper.AttachmentViewInfoMapper
import net.thunderbird.feature.mail.message.reader.api.domain.mapper.UNKNOWN_ATTACHMENT_SIZE
import net.thunderbird.feature.mail.message.reader.api.domain.mapper.toAttachmentUiItem
import net.thunderbird.feature.mail.message.reader.api.ui.attachment.AttachmentUiItem

/** Adapts a cached attachment to Thunderbird's attachment metadata so the shared mapper picks the UI item kind. */
private class UtAttachmentMetadata(index: Int, private val info: MailAttachmentInfo) :
    AttachmentViewInfoMapper.AttachmentMetadata<Part> {
    override val uri = "ut-attachment:$index"
    override val filename: String = info.displayName
    override val isSupportedImage = false
    override val isContentAvailable = true
    override fun getSize(): Long = if (info.size >= 0) info.size else UNKNOWN_ATTACHMENT_SIZE
    override fun isInlineAttachment() = false
    override fun getMimeType(): String = info.mimeType
    override fun getPart(): Part? = null
}

/** The UT side of Thunderbird's attachment mapper: the shared rules, English size text, no Android URIs. */
internal class UtAttachmentViewInfoMapper : AttachmentViewInfoMapper<Part> {
    override fun AttachmentViewInfoMapper.AttachmentMetadata<Part>.toUiItem(encrypted: Boolean) =
        toAttachmentUiItem(encrypted, ::formatReaderSize)

    override fun AttachmentUiItem<Part>.toDomainItem(): AttachmentViewInfoMapper.AttachmentMetadata<Part> {
        val item = this
        return object : AttachmentViewInfoMapper.AttachmentMetadata<Part> {
            override val uri = item.id.uri
            override val filename = item.filename
            override val isSupportedImage = item is AttachmentUiItem.InlinedImage
            override val isContentAvailable = item.downloaded
            override fun getSize() = item.size
            override fun isInlineAttachment() =
                item is AttachmentUiItem.InlinedImage || item is AttachmentUiItem.InlinedFile
            override fun getMimeType() = item.mimeType
            override fun getPart() = item.part
        }
    }
}

internal fun MailContent.readerAttachmentMetadata(): List<AttachmentViewInfoMapper.AttachmentMetadata<Part>> =
    attachments.mapIndexed { index, info -> UtAttachmentMetadata(index, info) }

/** For screens without a hosted reader view model, such as server search results. */
internal fun MailContent.readerAttachments(): List<AttachmentUiItem<*>> =
    with(UtAttachmentViewInfoMapper()) { readerAttachmentMetadata().map { it.toUiItem(encrypted = false) } }
