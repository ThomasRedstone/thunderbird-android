package net.thunderbird.feature.mail.message.composer.response

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import com.fsck.k9.mail.internet.MimeBodyPart
import com.fsck.k9.mail.internet.MimeMessage
import com.fsck.k9.mail.internet.MimeMessageHelper
import com.fsck.k9.mail.internet.MimeMultipart
import com.fsck.k9.mail.internet.TextBody
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.test.Test
import net.thunderbird.components.core.logging.testing.TestLogger

class MessageAttachmentTest {
    init {
        com.fsck.k9.mail.internet.BinaryTempFileBody.setTempDirectory(java.nio.file.Files.createTempDirectory("attach-test").toFile())
    }

    private class Bytes(
        override val name: String,
        override val mimeType: String?,
        private val data: ByteArray,
    ) : MessageAttachment {
        override val size: Long get() = data.size.toLong()
        override fun openStream(): InputStream = ByteArrayInputStream(data)
    }

    private fun serialize(vararg files: MessageAttachment): MimeMessage {
        val message = MimeMessage()
        message.setHeader("MIME-Version", "1.0")
        MimeMessageHelper.setBody(message, AttachmentParts.mixed(TextBody("hello"), files.toList()))
        val out = ByteArrayOutputStream().also { message.writeTo(it) }
        return MimeMessage.parseMimeMessage(ByteArrayInputStream(out.toByteArray()), true, TestLogger())
    }

    @Test
    fun `attachment part carries name, type, disposition and bytes`() {
        val data = ByteArray(300) { it.toByte() }
        val parsed = serialize(Bytes("data.bin", "application/x-test", data))
        val parts = (parsed.body as MimeMultipart).bodyParts
        assertThat(parts.size).isEqualTo(2)
        assertThat(parts[0].mimeType).isEqualTo("text/plain")
        assertThat(parts[1].mimeType).isEqualTo("application/x-test")
        assertThat(parts[1].getHeader("Content-Disposition").single()).contains("attachment")
        assertThat(parts[1].getHeader("Content-Disposition").single()).contains("data.bin")
        assertThat(parts[1].getHeader("Content-Transfer-Encoding").single()).isEqualTo("base64")
        val decoded = com.fsck.k9.mail.internet.MimeUtility.decodeBody(parts[1].body, TestLogger()).readBytes()
        assertThat(decoded.toList()).isEqualTo(data.toList())
    }

    @Test
    fun `missing type falls back to octet-stream and inline carries the content id`() {
        val part = AttachmentParts.create(Bytes("a.txt", null, byteArrayOf(1)), AttachmentParts.INLINE, "<cid1>")
        assertThat(part.getHeader("Content-Type").single()).contains("application/octet-stream")
        assertThat(part.getHeader("Content-Disposition").single()).contains("inline")
        assertThat(part.getHeader("Content-ID").single()).isEqualTo("<cid1>")
    }
}
