package net.thunderbird.feature.mail.message.reader.api.domain.mapper

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import net.thunderbird.feature.mail.message.reader.api.ui.attachment.AttachmentUiItem

class AttachmentUiItemsTest {
    private class Metadata(
        override val isSupportedImage: Boolean = false,
        override val isContentAvailable: Boolean = true,
        private val inline: Boolean = false,
        private val size: Long = 12,
    ) : AttachmentViewInfoMapper.AttachmentMetadata<Nothing> {
        override val uri = "uri"
        override val filename = "name.bin"
        override fun getSize() = size
        override fun isInlineAttachment() = inline
        override fun getMimeType() = "application/octet-stream"
        override fun getPart(): Nothing? = null
    }

    private fun item(metadata: Metadata) = metadata.toAttachmentUiItem(encrypted = false) { "$it B" }

    @Test
    fun `plain attachment is a file with formatted size`() {
        val item = item(Metadata())

        assertIs<AttachmentUiItem.File<*>>(item)
        assertEquals("12 B", item.formattedSize)
    }

    @Test
    fun `kinds follow image and inline flags`() {
        assertIs<AttachmentUiItem.RemoteImage<*>>(item(Metadata(isSupportedImage = true)))
        assertIs<AttachmentUiItem.InlinedImage<*>>(
            item(Metadata(isSupportedImage = true, isContentAvailable = false, inline = true)),
        )
        assertIs<AttachmentUiItem.InlinedFile<*>>(item(Metadata(inline = true)))
    }

    @Test
    fun `unknown size has no text`() {
        assertEquals("", item(Metadata(size = UNKNOWN_ATTACHMENT_SIZE)).formattedSize)
    }
}
