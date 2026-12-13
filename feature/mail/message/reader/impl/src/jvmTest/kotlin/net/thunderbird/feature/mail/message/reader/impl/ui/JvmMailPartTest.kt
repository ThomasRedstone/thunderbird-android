package net.thunderbird.feature.mail.message.reader.impl.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isSameInstanceAs
import com.fsck.k9.mail.internet.MimeBodyPart
import kotlin.test.Test
import net.thunderbird.feature.mail.message.reader.api.domain.mapper.AttachmentViewInfoMapper
import net.thunderbird.feature.mail.message.reader.api.ui.MessageReaderViewContract
import net.thunderbird.feature.mail.message.reader.api.ui.attachment.AttachmentUiItem
import net.thunderbird.feature.mail.message.reader.api.ui.attachment.AttachmentUri

class JvmMailPartTest {
    @Test
    fun `shared reader retains an engine MIME part on JVM`() {
        val part: MailPart = MimeBodyPart()
        val attachment = object : AttachmentViewInfoMapper.AttachmentMetadata<MailPart> {
            override val uri = "cache:fixture"
            override val filename = "fixture.pdf"
            override val isSupportedImage = false
            override val isContentAvailable = true
            override fun getSize() = 12L
            override fun isInlineAttachment() = false
            override fun getMimeType() = "application/pdf"
            override fun getPart() = part
        }
        val testSubject = MessageReaderViewModel(JvmAttachmentMapper())

        testSubject.event(
            MessageReaderViewContract.Event.UpdateAttachments(
                nonInlineAttachments = listOf(attachment),
                extraNonInlineAttachments = emptyList(),
            ),
        )

        val displayed = testSubject.state.value.attachments.single()
        assertThat(displayed.part).isSameInstanceAs(part)
        assertThat(displayed.filename).isEqualTo("fixture.pdf")
        assertThat(displayed.mimeType).isEqualTo("application/pdf")
    }
}

private class JvmAttachmentMapper : AttachmentViewInfoMapper<MailPart> {
    override fun AttachmentViewInfoMapper.AttachmentMetadata<MailPart>.toUiItem(
        encrypted: Boolean,
    ): AttachmentUiItem<MailPart> = AttachmentUiItem.File(
        id = AttachmentUri(uri),
        filename = filename,
        formattedSize = "12 B",
        size = getSize(),
        mimeType = getMimeType(),
        part = getPart(),
        downloaded = isContentAvailable,
        encrypted = encrypted,
    )

    override fun AttachmentUiItem<MailPart>.toDomainItem(): AttachmentViewInfoMapper.AttachmentMetadata<MailPart> =
        error("Unused by this reader path")
}
