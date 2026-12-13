package net.thunderbird.app.ubuntutouch

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId

/** A bounded byte page, not a MIME projection. All cached bytes remain reachable through subsequent pages. */
internal class MailSourcePage(val offset: Long, val totalBytes: Long, val complete: Boolean, bytes: ByteArray) {
    val sizeBytes = bytes.size
    val nextOffset: Long? get() = (offset + sizeBytes).takeIf { it < totalBytes }
    val previousOffset: Long? get() = (offset - SOURCE_PAGE_BYTES).coerceAtLeast(0).takeIf { offset > 0 }

    init {
        require(offset >= 0 && totalBytes >= offset && bytes.size <= SOURCE_PAGE_BYTES)
        require(bytes.size.toLong() == minOf(SOURCE_PAGE_BYTES.toLong(), totalBytes - offset))
    }

    val text = escapedSourceBytes(bytes)

    override fun toString(): String = "MailSourcePage(redacted)"
}

/**
 * One page of the stored message as Thunderbird serialises it ([com.fsck.k9.mail.Message.writeTo], the bytes Android
 * saves and sends). Only the page is kept in memory; the message is streamed past it.
 */
internal fun storedMessageSource(
    stores: UtMessageStoreProvider,
    account: AccountId,
    folder: String,
    uid: String,
    offset: Long,
): MailSourcePage {
    require(offset >= 0 && offset % SOURCE_PAGE_BYTES == 0L && offset < Long.MAX_VALUE)
    return stores.withStoredMessage(account, folder, uid) { message ->
        val window = WindowOutput(offset)
        message.writeTo(window)
        check(offset < window.total || (offset == 0L && window.total == 0L)) {
            "Stored message source page unavailable"
        }
        MailSourcePage(offset, window.total, message.isSet(Flag.X_DOWNLOADED_FULL), window.bytes())
    }
}

/** Counts everything written and keeps only the one page that starts at [start]. */
private class WindowOutput(private val start: Long) : OutputStream() {
    private val page = ByteArrayOutputStream()
    var total = 0L
        private set

    fun bytes(): ByteArray = page.toByteArray()

    override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)

    override fun write(bytes: ByteArray, offset: Int, length: Int) {
        val from = maxOf(start - total, 0L)
        val room = SOURCE_PAGE_BYTES - page.size()
        if (from < length && room > 0) {
            page.write(bytes, offset + from.toInt(), minOf(length - from, room.toLong()).toInt())
        }
        total += length
    }
}

/** Escapes backslashes too, so binary, non-ASCII and control bytes are unambiguous and cannot inject bidi controls. */
internal fun escapedSourceBytes(bytes: ByteArray): String = buildString {
    bytes.forEach {
        val value = it.toInt() and 0xff
        when (value) {
            '\n'.code -> append('\n')
            '\\'.code -> append("\\\\")
            in ' '.code..'~'.code -> append(value.toChar())
            else -> append("\\x").append(HEX[value shr HEX_DIGIT_BITS]).append(HEX[value and HEX_DIGIT_MASK])
        }
    }
}

internal const val SOURCE_PAGE_BYTES = 32768
private const val HEX = "0123456789abcdef"

private const val HEX_DIGIT_BITS = 4
private const val HEX_DIGIT_MASK = 15
