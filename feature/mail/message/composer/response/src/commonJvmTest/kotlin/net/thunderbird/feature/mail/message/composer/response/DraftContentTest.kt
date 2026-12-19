@file:Suppress("FunctionNaming")

package net.thunderbird.feature.mail.message.composer.response

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.hasSize
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.internet.MessageExtractor
import com.fsck.k9.mail.internet.MimeMessage
import com.fsck.k9.mail.internet.MimeMessageHelper
import com.fsck.k9.mail.internet.TextBody
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.file.Files
import kotlin.test.Test
import net.thunderbird.components.core.logging.testing.TestLogger

class DraftContentTest {
    init {
        BinaryTempFileBody.setTempDirectory(Files.createTempDirectory("draft-content-test").toFile())
    }

    private class Bytes(
        override val name: String,
        override val mimeType: String?,
        private val data: ByteArray,
        override val contentId: String? = null,
    ) : MessageAttachment {
        override val size: Long get() = data.size.toLong()
        override val inline: Boolean get() = contentId != null
        override fun openStream(): InputStream = ByteArrayInputStream(data)
    }

    private val reader = DraftContentReader(MessageExtractor(TestLogger()), TestLogger())

    private fun roundTrip(text: String, html: String?, vararg files: MessageAttachment): MimeMessage {
        val message = MimeMessage()
        message.setHeader("MIME-Version", "1.0")
        val body = if (html != null) {
            AttachmentParts.withHtml(TextBody(text), TextBody(html), files.toList())
        } else {
            AttachmentParts.mixed(TextBody(text), files.toList())
        }
        MimeMessageHelper.setBody(message, body)
        val out = ByteArrayOutputStream().also { message.writeTo(it) }
        return MimeMessage.parseMimeMessage(ByteArrayInputStream(out.toByteArray()), true, TestLogger())
    }

    @Test
    fun `text, html and an attachment come back equal`() {
        val data = ByteArray(2000) { (it * 7).toByte() }
        val html = "<p>Hello <b>there</b> é</p>"

        val content = reader.read(roundTrip("Hello there é", html, Bytes("report.pdf", "application/pdf", data)))

        assertThat(content.text).isEqualTo("Hello there é")
        assertThat(content.html).isEqualTo(html)
        assertThat(content.attachments).hasSize(1)
        assertThat(content.attachments[0].name).isEqualTo("report.pdf")
        assertThat(content.attachments[0].mimeType).isEqualTo("application/pdf")
        assertThat(content.attachments[0].bytes.toList()).isEqualTo(data.toList())
    }

    @Test
    fun `a text-only draft has no html`() {
        val content = reader.read(roundTrip("plain", null, Bytes("a.txt", "text/plain", "abc".toByteArray())))

        assertThat(content.text).isEqualTo("plain")
        assertThat(content.html).isNull()
        assertThat(content.attachments.single().bytes.toList()).isEqualTo("abc".toByteArray().toList())
    }

    @Test
    fun `an inline image keeps its content id and is read apart from the files`() {
        val image = byteArrayOf(1, 2, 3, 4)
        val content = reader.read(
            roundTrip(
                "t",
                "<img src=\"cid:img1\">",
                Bytes("pic.png", "image/png", image, contentId = "img1"),
                Bytes("note.txt", "text/plain", "n".toByteArray()),
            ),
        )

        val inline = content.attachments.single { it.inline }
        assertThat(inline.contentId).isEqualTo("img1")
        assertThat(inline.bytes.toList()).isEqualTo(image.toList())
        assertThat(content.attachments.single { !it.inline }.name).isEqualTo("note.txt")
    }

    @Test
    fun `an attachment over the limit fails the read instead of being dropped`() {
        val message = roundTrip("t", null, Bytes("big.bin", "application/octet-stream", ByteArray(100)))

        assertFailure { reader.read(message, maxAttachmentBytes = 50) }
            .isInstanceOf(DraftAttachmentTooLargeException::class)
    }
}
