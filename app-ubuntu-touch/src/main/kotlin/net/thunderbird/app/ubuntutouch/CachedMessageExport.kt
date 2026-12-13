package net.thunderbird.app.ubuntutouch

import java.io.OutputStream
import java.nio.channels.FileChannel
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import net.thunderbird.feature.account.AccountId

/**
 * A consistent .eml lease of a message the store holds in full, serialised by Thunderbird's own `Message.writeTo`
 * (what Android saves). The transfer owner must retain it until collection/finalization.
 */
internal class CachedMessageExport(private val stores: UtMessageStoreProvider, private val exportRoot: Path) {
    @Suppress("TooGenericExceptionCaught") // Clean up this lease on any failure, preserving the cause.
    fun prepare(
        account: AccountId,
        folder: String,
        uid: String,
        reserved: (Path) -> Unit = {},
        checkActive: () -> Unit = {},
    ): PreparedAttachment {
        checkActive()
        var target: AttachmentTarget? = null
        try {
            // The message is reassembled once and written from that one snapshot.
            val size = stores.withStoredMessage(account, folder, uid) { message ->
                check(isStoredMessageComplete(message)) {
                    "Complete cached message required for export"
                }
                val owned = AttachmentTarget.create(exportRoot, "message.eml").also { target = it }
                // The journal uses a separate atomic file, so its durable reservation survives a crash.
                reserved(owned.file)
                val counted = CheckedCountingOutput(owned.open(), checkActive)
                counted.use { message.writeTo(it) }
                checkActive()
                FileChannel.open(owned.file, StandardOpenOption.WRITE).use { it.force(true) }
                counted.size
            }
            checkActive()
            return PreparedAttachment(checkNotNull(target), "message.eml", "message/rfc822", size)
        } catch (failure: Throwable) {
            try {
                target?.close()
            } catch (cleanup: Throwable) {
                failure.addSuppressed(cleanup)
            }
            throw failure
        }
    }
}

/** Counts what passes through and lets the owner cancel between writes. */
private class CheckedCountingOutput(private val output: OutputStream, private val checkActive: () -> Unit) :
    OutputStream() {
    var size = 0L
        private set

    override fun write(value: Int) {
        checkActive()
        output.write(value)
        size++
    }

    override fun write(bytes: ByteArray, offset: Int, length: Int) {
        checkActive()
        output.write(bytes, offset, length)
        size += length
    }

    override fun flush() = output.flush()
    override fun close() = output.close()
}
