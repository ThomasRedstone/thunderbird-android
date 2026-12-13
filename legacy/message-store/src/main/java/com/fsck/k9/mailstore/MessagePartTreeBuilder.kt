package com.fsck.k9.mailstore

import com.fsck.k9.mail.BodyPart
import com.fsck.k9.mail.Message
import com.fsck.k9.mail.Multipart
import com.fsck.k9.mail.Part
import com.fsck.k9.mail.internet.MimeMultipart
import com.fsck.k9.mail.internet.MimeUtility
import com.fsck.k9.mail.message.MessageHeaderParser
import com.fsck.k9.storage.messages.DataLocation
import net.thunderbird.core.common.exception.MessagingException
import java.io.ByteArrayInputStream
import java.io.File

/** One row of the `message_parts` table, in the columns [MessagePartTreeBuilder] needs. */
class MessagePartRow(
    val id: Long,
    val parentId: Long,
    val mimeType: String?,
    val size: Long,
    val header: ByteArray?,
    val dataLocation: Int,
    val serverExtra: String?,
    val encoding: String?,
    val data: ByteArray?,
    val preamble: ByteArray?,
    val epilogue: ByteArray?,
    val boundary: String?,
)

/** Creates the parts of the tree, so a platform can hand out its own part classes (Android's `LocalBodyPart`). */
interface MessagePartFactory {
    @Throws(MessagingException::class)
    fun createBodyPart(partId: Long, size: Long): BodyPart
    @Throws(MessagingException::class)
    fun createInnerMessage(partId: Long): Message
}

/** The columns of `message_parts` that [MessagePartTreeBuilder] reads, in the order of [MessagePartRow]. */
val MESSAGE_PART_COLUMNS = arrayOf(
    "id",
    "parent",
    "mime_type",
    "decoded_body_size",
    "header",
    "data_location",
    "server_extra",
    "encoding",
    "data",
    "preamble",
    "epilogue",
    "boundary",
)

/**
 * Rebuilds the part tree of a stored message from its `message_parts` rows, which must arrive ordered by `seq`.
 *
 * This is Thunderbird's own reassembly (it was `LocalFolder.loadMessageParts`); Android and Ubuntu Touch both use
 * it. The [root] part keeps the headers its caller gave it.
 */
class MessagePartTreeBuilder(
    private val root: Part,
    private val rootPartId: Long,
    private val factory: MessagePartFactory,
    private val attachmentFile: (partId: Long) -> File,
) {
    private val partById = mutableMapOf<Long, Part>()

    fun add(row: MessagePartRow) {
        val part: Part
        if (row.id == rootPartId) {
            part = root
        } else {
            val parentPart = checkNotNull(partById[row.parentId]) { "Parent part not found" }
            val parentMimeType = parentPart.mimeType
            when {
                MimeUtility.isMultipart(parentMimeType) -> {
                    val bodyPart = factory.createBodyPart(row.id, row.size)
                    (parentPart.body as Multipart).addBodyPart(bodyPart)
                    part = bodyPart
                }
                MimeUtility.isMessage(parentMimeType) -> {
                    val innerMessage = factory.createInnerMessage(row.id)
                    parentPart.body = innerMessage
                    part = innerMessage
                }
                else -> error("Parent is neither a multipart nor a message")
            }
            row.header?.let { MessageHeaderParser.parse(ByteArrayInputStream(it), part::addRawHeader) }
        }
        partById[row.id] = part
        part.setServerExtra(row.serverExtra)

        if (MimeUtility.isMultipart(row.mimeType)) {
            val multipart = MimeMultipart(row.mimeType, row.boundary)
            part.body = multipart
            multipart.preamble = row.preamble
            multipart.epilogue = row.epilogue
        } else if (row.dataLocation == DataLocation.IN_DATABASE) {
            row.data?.let { part.body = BinaryMemoryBody(it, row.encoding) }
        } else if (row.dataLocation == DataLocation.ON_DISK) {
            val file = attachmentFile(row.id)
            if (file.exists()) part.body = FileBackedBody(file, row.encoding)
        }
    }
}
