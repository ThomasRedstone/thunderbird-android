package com.fsck.k9.message

import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.InputStream
import net.thunderbird.feature.mail.message.composer.response.MessageAttachment

/**
 * Android's adapter: an [Attachment] whose bytes were already copied to a cache file.
 * A missing file reads as empty.
 */
internal class FileMessageAttachment(private val attachment: Attachment) : MessageAttachment {
    private val file = File(attachment.fileName.orEmpty())

    override val name: String get() = attachment.name.orEmpty()
    override val mimeType: String? get() = attachment.contentType
    override val size: Long? get() = attachment.size

    override fun openStream(): InputStream = try {
        FileInputStream(file)
    } catch (_: FileNotFoundException) {
        ByteArrayInputStream(ByteArray(0))
    }

    override fun contentLength(): Long = file.length()
}
