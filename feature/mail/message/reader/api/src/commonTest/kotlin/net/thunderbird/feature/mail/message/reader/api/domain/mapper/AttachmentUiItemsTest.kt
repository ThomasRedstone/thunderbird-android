package net.thunderbird.feature.mail.message.reader.api.domain.mapper

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.prop
import kotlin.test.Test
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
        assertThat(item(Metadata()))
            .isInstanceOf<AttachmentUiItem.File<*>>()
            .prop(AttachmentUiItem.File<*>::formattedSize)
            .isEqualTo("12 B")
    }

    @Test
    fun `kinds follow image and inline flags`() {
        assertThat(item(Metadata(isSupportedImage = true))).isInstanceOf<AttachmentUiItem.RemoteImage<*>>()
        assertThat(item(Metadata(isSupportedImage = true, isContentAvailable = false, inline = true)))
            .isInstanceOf<AttachmentUiItem.InlinedImage<*>>()
        assertThat(item(Metadata(inline = true))).isInstanceOf<AttachmentUiItem.InlinedFile<*>>()
    }

    @Test
    fun `unknown size has no text`() {
        assertThat(item(Metadata(size = UNKNOWN_ATTACHMENT_SIZE)).formattedSize).isEqualTo("")
    }
}
